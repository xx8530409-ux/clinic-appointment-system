# 進度紀錄

## 階段 ① 骨架與 Docker Compose — 已完成並驗證（2026-12-28）

### 已完成

- Maven Monorepo：父 `pom.xml`（Java 21、Spring Boot 4.1.1）+ `api-gateway`、`appointment-service`、`patient-service`、`health-ai-service`（無 schedule-service，排班併入 appointment）。
- 每服務最小可啟動應用程式 + Actuator `/actuator/health`；本階段未寫 Entity／業務 API。
- 四個服務 Multi-stage Dockerfile；`compose.yml`（Gateway、3 業務服務、MySQL 8.4、RabbitMQ、Chroma、Keycloak），MySQL/Chroma 具名 Volume，主要服務 healthcheck + `depends_on: service_healthy`。
- `.env.example`、`.gitignore`、`.dockerignore`；`README.md`、`docs/architecture.md` 初版。
- Profiles：預設（local）／`docker`／`test`（appointment・patient 用 H2，其餘不依賴外部服務）。

### 已驗證

- `mvn test`：4 模組 BUILD SUCCESS（各 1 contextLoads，test profile）。
- `docker compose up --build`：8 個容器全數 healthy；4 個 Spring 服務 `/actuator/health` 回 `UP`。
- MySQL：`clinic` 帳號僅可見 `appointment_db`、`patient_db`（init script 建立，密碼只來自環境變數）。
- Gateway 路由抽驗：`/api/v1/departments`、`/api/v1/patients/me`、`/api/v1/health-ai/ask` 均轉發至下游（下游 404 格式）；未知路徑為 Gateway 自身 404。
- 驗證後已 `docker compose down`（保留 Volume，未 `-v`）。

### 驗收後小修正：MySQL 埠與帳號隔離（2026-12-28）

- MySQL 對外連接埠預設改為 13306（容器內仍 3306）：`compose.yml` 的 `${MYSQL_PORT:-13306}`、`.env.example` 與本機 `.env` 同步。
- MySQL 帳號依服務隔離：`appointment_user` 僅授權 `appointment_db`、`patient_user` 僅授權 `patient_db`，密碼分別由 `APPOINTMENT_DB_PASSWORD`、`PATIENT_DB_PASSWORD` 提供；health-ai-service 不使用 MySQL 帳號。舊共用 `clinic` 帳號已移除。
- 既有 Volume 不會自動重跑初始化腳本，故 initialization script 改為冪等（CREATE/ALTER USER 同步密碼），既有環境以 `docker compose exec mysql bash /docker-entrypoint-initdb.d/01-create-databases.sh` 完成遷移（未用 `down -v`、未刪資料；步驟已寫入 README）。
- 已驗證：`mvn test` BUILD SUCCESS；`docker compose up --build` 全數 healthy，Gateway 與三個業務服務 health 均 `UP`；兩帳號 `SHOW DATABASES` 只看見自己的 schema，跨 schema 存取回 `ERROR 1044`，`SHOW GRANTS` 僅各自 schema 的 `ALL PRIVILEGES`。
- 驗證後已 `docker compose down`（保留 Volume，未 `-v`）。

### 重要決策

- Gateway 用 Spring Cloud 2025.1.6 的 `spring-cloud-starter-gateway-server-webflux`，設定前綴為 `spring.cloud.gateway.server.webflux`；Boot 4 的 Web starter 名稱為 `spring-boot-starter-webmvc`。
- health-ai-service 階段 ① 不引入 JPA（規格上其資料在 Chroma）；appointment／patient 先行引入 JPA + H2(test)。
- Dockerfile 以專案根目錄為 build context（Compose 已如此設定），在 build stage 先 `mvn -N install` 父 POM 再建子模組，否則子模組看不到 `../pom.xml`。
- Chroma 1.4.1 persist 路徑為 `/data`，Volume 掛載於此；Chroma 與 Keycloak 映像內無 curl/python，healthcheck 改用 `bash /dev/tcp` HTTP probe。

### 已知問題／下一步

- 本機 3306 被既有 MySQL 占用：已改預設對外埠為 13306（見上方小修正），不再需要臨時覆寫。
- **已知風險 1（第 ⑤ 階段）**：Spring Boot 4.1.1 與 Spring Cloud 2025.1.6 目前已實測可建置、啟動與 Gateway 路由；第 ⑤ 階段加入 OAuth2 依賴時必須再次驗證相容性，不得未經確認自行降版或換框架。
- **已知風險 2（第 ⑤ 階段）**：Keycloak 目前是 dev 模式且未持久化；第 ⑤ 階段必須改成可重現的設定方式，例如 Realm 匯入檔或持久化資料庫，避免容器重建後 Realm、Client、User、Role 消失。
- 本機已依 `.env.example` 建立 `.env`（gitignored），勿 commit。

## 階段 ②A appointment-service 資料層 — 已完成並驗證（2026-12-28）

### 已完成（僅 appointment-service）

- JPA Auditing：`BaseEntity`（`createdAt`／`updatedAt`），主程式啟用 `@EnableJpaAuditing`。
- Entity 與資料表：`Department`（department，`code` 唯一）、`Doctor`（doctor，ManyToOne Department）、`ScheduleSlot`（schedule_slot，ManyToOne Doctor、`OPEN/CLOSED` Enum、`@Version`、同醫師同日期同開始時間唯一、capacity/reservedCount 不得小於 0）、`Appointment`（appointment，ManyToOne ScheduleSlot、`patientId` 純識別碼無外鍵、`BOOKED/CHECKED_IN/COMPLETED/CANCELLED` Enum、醫師／科別／時段快照、bookedAt/cancelledAt、`@Version`）、`AppointmentHistory`（appointment_history，ManyToOne Appointment、fromStatus 可空、changedBy/reason/changedAt）。關聯皆 LAZY，無 cascade delete。
- Repository：`DepartmentRepository`（依 code、啟用中清單）、`DoctorRepository`（依科別啟用中醫師）、`ScheduleSlotRepository`（依科別＋醫師＋日期、依科別＋日期、依醫師＋日期、依日期，皆分頁＋EntityGraph doctor/department 避免 N+1）、`AppointmentRepository`（依 patientId 分頁）、`AppointmentHistoryRepository`（依 appointmentId、`changedAt` 升序）。
- DDL 策略：local／docker 為 `update`（建立／更新資料表，不刪資料）；test 為 `create-drop`（H2 記憶體）。相依沿用階段 ① 已在 POM 的 JPA/MySQL/H2（Boot 4.1.1 管理版本，無降版）；Boot 4 的 `@DataJpaTest` 需新增 `spring-boot-starter-data-jpa-test`（test scope）。
- 未做：patient-service 資料層、種子資料、Controller／DTO／Service 業務流程、Keycloak、RabbitMQ、Spring AI。

### 已驗證

- `mvn test`：BUILD SUCCESS，共 11 測試（appointment 8：1 contextLoads + 7 `@DataJpaTest`，涵蓋儲存讀回、關聯、Auditing 時間、兩項唯一限制、排班分頁排序、依病人查預約，全部 H2 不依賴外部服務）。
- `docker compose up --build -d`：8 容器全 healthy；Gateway 與三個業務服務 health 均 `UP`。
- MySQL `appointment_db`（以 `appointment_user` 檢查）：已建立 `department`、`doctor`、`schedule_slot`、`appointment`、`appointment_history` 五張表。
- 驗證後已 `docker compose down`（保留 Volume，未 `-v`）。

### 尚未完成（第二階段 B）

- patient-service Entity／Repository／Auditing（`patient`、`reminder_log`）。
- 種子資料。
- `docs/backlogs.md` 階段 ② 其餘項目因混含 patient／種子資料，尚未勾選（僅「appointment-service Entity 與關聯」已完成勾選）。

### 下一步

第二階段 B（patient-service 資料層）。開始前請先確認並 Git commit 第二階段 A 成果。

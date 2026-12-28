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

## 階段 ②B patient-service 資料層與種子資料 — 已完成並驗證（2026-12-28）

### 已完成（第二階段全部完成）

- patient-service JPA：Auditing 基底（createdAt/updatedAt）＋`@EnableJpaAuditing`；local/docker DDL `update`、test `create-drop`（H2）；新增 Boot 4.1.1 `spring-boot-starter-data-jpa-test`（test scope）。
- Entity 與資料表：`Patient`（patient；keycloakSubject 唯一可空、email 可空且刻意不唯一——身分鍵為 keycloakSubject、未綁定帳號者 email 未驗證，`findByEmail` 回傳清單、Gender Enum、active、@Version，無身分證字號／病歷／診斷／用藥欄位）、`ReminderLog`（reminder_log；ManyToOne Patient LAZY、appointmentId 純識別碼、eventId 唯一供冪等、ReminderType/ReminderStatus Enum、scheduledAt/sentAt/message/retryCount（≥0）/failureReason）。無 cascade delete。
- Repository：`PatientRepository`（依 keycloakSubject、依 email 清單、啟用中分頁）、`ReminderLogRepository`（依 eventId、依 patientId 分頁、依 appointmentId＋scheduledAt 升序）。
- 種子資料（冪等，`@Profile("!test")` ＋ `app.seed.enabled`／`SEED_ENABLED` 開關，啟用／停用見 README）：
  - appointment：3 科別（FAMILY 家醫科／IM 內科／DERM 皮膚科，依 code 找或建）、每科 1 位示範醫師、共 10 個排班（執行當天相對 +1~+7 天、OPEN、reservedCount=0，含 1 個容量 1 時段供後續併發 Demo，無假預約，依醫師＋日期＋開始時間自然鍵避免重複）。
  - patient：2 位示範病人（example.com 信箱，依 email 找或建，keycloakSubject 留空）；不建立 ReminderLog 假事件。
- 未做：Controller／DTO／Service 業務流程、Keycloak、RabbitMQ、Spring AI（皆屬後續階段）。

### 已驗證

- `mvn test`：BUILD SUCCESS，共 19 測試（appointment 9、patient 8、gateway 1、health-ai 1；含兩邊 `@DataJpaTest` 關聯／Auditing／唯一限制／分頁排序與種子執行兩次不重複測試，全 H2）。
- `docker compose up --build -d`：8 容器全 healthy，Gateway 與三個業務服務 health 均 `UP`。
- `patient_db`：`patient`、`reminder_log` 已建立；種子數量 patients=2（示範病人 2、reminder_log=0）、departments=3、doctors=3、slots=10（OPEN 且 reservedCount=0、最小容量 1、日期為當天 +1~+7 天）。
- 重啟 appointment-service 與 patient-service 後數量不變（3／3／10、病人 2），冪等確認。
- 驗證後已 `docker compose down`（保留 Volume，未 `-v`）。`docs/backlogs.md` 第二階段項目全數勾選。

### 設計更正：Patient phone／birthDate／gender（第二階段 B 後）

- `Patient.phone`：`@NotBlank` ＋資料庫 NOT NULL（聯絡與提醒需要）；`Patient.birthDate`：`@NotNull` ＋資料庫 NOT NULL（由生日算年紀，不新增 age 欄位）；`Gender` 只保留 `FEMALE`、`MALE`、`NEUTRAL`（移除 OTHER、UNKNOWN），引用僅在該 Enum 本身。
- 既有資料表處理（未刪 Volume、未 down -v）：檢查時 `phone`／`birth_date` 為可空、`gender` 為含 OTHER/UNKNOWN 的 enum，但 2 位示範病人電話與生日皆完整、gender 為 FEMALE/MALE。新增可重複遷移 `docker/mysql/migration/02-patient-phone-birthdate-gender.sql`（補假資料→OTHER/UNKNOWN 改 NEUTRAL→ALTER 為 NOT NULL 與 enum 三值），已在既有 Volume 執行；執行後兩欄 IS_NULLABLE=NO、gender enum 為三值。
- `ReminderLog.failureReason` 語意確認正確（提醒送出失敗原因，如逾時、聯絡資料格式錯誤、重試用完），已補欄位註解；預約已滿不建立 ReminderLog。
- 測試：新增空白 phone 與 null birthDate 不可儲存、Gender 三值斷言，種子測試補電話／生日／gender 斷言。`mvn test` BUILD SUCCESS 共 22 測試；`docker compose up --build -d` 8 容器 healthy、Gateway 與三服務 health 均 UP；`patient_db` 兩表存在、示範病人無缺值；重啟兩服務後數量仍 dept=3／doctors=3／slots=10／patients=2／reminder_log=0。驗證後已 `docker compose down`（保留 Volume）。
- `docs/backlogs.md` 第二階段維持已完成，第三階段未勾選、未開始。

### 下一步

第三階段（業務 API）。開始前請先確認並 Git commit 第二階段成果（含本次設計更正）。

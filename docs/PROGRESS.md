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

## 階段 ③A 查詢 API（科別、醫師、排班）— 已完成並驗證（2026-12-30）

### 已完成（僅 appointment-service 查詢面 + Gateway 文件路由）

- 統一回應 `ApiResponse`（success／code／message／data／page；分頁 metadata 含 page、size、totalElements、totalPages）與全域例外處理：查無資料 404（DEPARTMENT_NOT_FOUND／DOCTOR_NOT_FOUND／SCHEDULE_SLOT_NOT_FOUND）、參數錯誤 400（INVALID_PARAMETER／INVALID_SORT）、未預期錯誤 500（INTERNAL_ERROR，不回 stack trace／SQL／設定，僅伺服器端 log）。
- DTO（不回傳 Entity）：`DepartmentResponse`、`DoctorResponse`、`ScheduleSlotResponse`；`remainingCount = max(0, capacity − reservedCount)`，異常（reservedCount > capacity）時回 0 並在 Service 以 WARN log 標示，不修正資料庫（本次種子資料無此異常，僅單元測試覆蓋）。
- 端點（皆 `/api/v1`，經 Gateway）：`GET /departments`（active、依 id 升序、空回空清單）、`GET /doctors?departmentId=`（可選；不存在 404、存在無醫師回空、帶科別資訊）、`GET /schedule-slots?departmentId=&doctorId=&date=&page=&size=&sort=`（預設今天含以後 OPEN；過去 date 回空清單；科別／醫師不存在 404；科別與醫師不匹配回空清單；page 從 0、size 預設 20 最大 100，超範圍 400 不靜默修正；排序白名單 slotDate／startTime／endTime／capacity／id，格式 `field[,asc\|desc]`、多欄位 `;`、自動補 id 升序 tiebreaker）、`GET /schedule-slots/{id}`（不存在 404）。
- 分層：Controller 只綁參數，規則在 `AppointmentQueryService`（`@Transactional(readOnly=true)`），Repository 只存取。N+1：醫師查詢 EntityGraph 帶 department；排班清單 `searchOpenSlots` 以 JOIN FETCH doctor＋department（many-to-one 不增列）＋獨立 countQuery，單筆沿用既有 EntityGraph `findById`。
- SpringDoc 3.1.1（以 Spring Boot 4.1.0 建置、與 4.1.1 同屬 4.1 線，已建置／測試／啟動驗證，非降版）加入 appointment-service；三組端點含 summary／參數／回應說明；Gateway 新增 appointment-service-docs 路由轉送 `/v3/api-docs/**`、`/swagger-ui/**`。Boot 4.1.1 另需 `spring-boot-starter-webmvc-test`（test scope，同 data-jpa-test 模式）才有 `@WebMvcTest`／`@AutoConfigureMockMvc`。
- 時區修正：容器預設 UTC 與台灣時間在凌晨差一天（「今天」判斷錯誤），appointment-service Dockerfile ENTRYPOINT 加 `-Duser.timezone=Asia/Taipei`。
- 未做：掛號、取消、報到、完成、排班建立／修改、病人 API、Keycloak、RabbitMQ、Spring AI（第三階段 B 之後）。查詢 API 不修改 reservedCount 或任何資料。本階段無寫入端點，故無 `@Valid` request body；驗證 starter 與例外處理已就緒供第三階段 B 使用。

### 已驗證

- `mvn test`：BUILD SUCCESS，共 53 測試（appointment 40：Service 16、MockMvc 10、Repository 查詢 4、OpenAPI 1、既有 9；patient 11、gateway 1、health-ai 1），全 H2／mock，不依賴外部服務。
- `docker compose up --build -d`：8 容器 healthy；Gateway 與三個業務服務 health 均 `UP`。（埠與種子累積問題已於下方 commit 前修正更正。）
- 經 Gateway 實際呼叫：departments=3、doctors=3、`doctors?departmentId=1` 僅回該科醫師；排班總數當時為 27（跨多日種子累積，已於下方修正清理為 10），範例 slot id=11（capacity=1、reservedCount=0、remainingCount=1）；dept=1&doctor=3 不匹配回空清單；過去 date 回空；未知科別／排班回 404 與正確錯誤碼；page=-1、不支援 sort 回 400。
- Swagger UI：直連 `http://localhost:8081/swagger-ui.html` 與經 Gateway `http://localhost:18080/swagger-ui.html` 均可開啟且 api-docs／UI 資源載入正常，四個查詢端點可操作。
- 驗證後已 `docker compose down`（保留 Volume，未 `-v`）。`docs/backlogs.md` 僅勾選第三階段 A 查詢相關項目，第三階段 B 項目未誤勾。

### 第三階段 A commit 前修正（2026-12-30，尚未 commit／push）

- **Gateway 預設對外埠固定 18080**：本機 8080 是課程既有 Keycloak 容器（`quay.io/keycloak/keycloak:26.8.2`，`0.0.0.0:8080->8080`，未更動）；先前對 8080 的誤判已更正，回應 `/admin/` 導向即其 Admin Console。`compose.yml` 改 `${API_GATEWAY_PORT:-18080}:8080`、`.env.example` 與本機 `.env`（gitignored）同步改 18080；Gateway 容器內仍 8080，clinic 專案 Keycloak 對外 8088、三業務服務 8081/8082/8083、MySQL 13306 不變。README 架構圖與 port 表、Swagger 網址同步為 `localhost:18080`。
- **查詢規則補齊**：醫師未指定科別時只回 doctor.active 且 department.active；指定科別不存在或停用回 404 `DEPARTMENT_NOT_FOUND`。排班清單只回 OPEN、醫師與科別皆啟用、且開始日期時間在 Asia/Taipei 現在之後（今天只回 startTime 晚於現在；明確過去 date 回空）；指定停用科別／不存在或停用醫師回對應 404；不匹配回空；分頁 totalElements 與篩選後結果一致（countQuery 同步新條件）。單筆排班詳情維持可查（過去/CLOSED 不改 404）。
- **Clock**：`AppointmentQueryService` 與種子注入 `Clock`（`ClockConfig` 提供 Asia/Taipei 系統時鐘），不再依賴 JVM 預設時區；Dockerfile 的 `-Duser.timezone=Asia/Taipei` 保留。測試全用固定 Clock。後續 patient-service、health-ai-service 也應統一 Asia/Taipei 時區策略（本次不擴大修改其業務程式）。
- **種子不累積**：種子先以 clinic 現在時間查 `countFutureOpenSlots`，已有任何未來 OPEN 排班即整批略過排班建立；沒有（空庫或只有過去/CLOSED）才建立恰好 10 筆未來 OPEN（reservedCount 皆 0、含 1 筆 capacity=1）。科別／醫師自然鍵冪等不變。
- **現有資料清理（已核准條件下執行）**：`docker compose down`（保留 Volume、未 `-v`，未動課程 Keycloak）→ 只啟本專案 MySQL 查詢：清理前 schedule_slot=30、appointment=0、appointment_history=0、reserved_count≠0 為 0，條件成立才 `DELETE FROM schedule_slot`（department=3、doctor=3 未刪）；完整 Compose 啟動後新種子建立 10 筆，重啟 appointment-service 後仍為 10 筆（API `totalElements=10`、DB count=10）。
- **驗證**：`mvn test` BUILD SUCCESS 共 61 測試（appointment 48、patient 11、gateway 1、health-ai 1）；不加環境變數覆寫直接 `docker compose up --build -d` 即在 18080 啟動，8 容器 healthy、Gateway 與三服務 health UP（課程 Keycloak 仍在 8080、Up 6 小時未受影響）；經 Gateway departments=3、doctors=3、指定科別僅回該科、slots `size=20` 恰 10 筆皆未來 OPEN（第一筆 capacity=1、remainingCount=1）、不匹配與過去日期空清單、未知科別／醫師正確 404；Gateway 與直連 Swagger 皆可開啟；驗證後 `docker compose down` 保留 Volume。

- **Swagger Execute server URL 修正**：先前 `OpenApiConfig` 未設 servers，SpringDoc 會依請求推導絕對 server URL；經 Gateway 開啟時推導出 Docker 內部主機 `http://appointment-service:8081`，瀏覽器 Execute 無法解析（Failed to fetch）。已在 OpenAPI 明確設定相對 server `/`，Swagger UI 以目前頁面來源組成請求：經 Gateway（18080）呼叫 `http://localhost:18080/api/v1/...`、直連呼叫 `http://localhost:8081/api/v1/...`，不寫死任一 host:port，也未新增 CORS。`OpenApiEndpointTest` 新增斷言：servers 恰為 `/` 且文件不含 appointment-service／localhost:18080／localhost:8081，四支查詢端點仍在。驗證：`mvn test` 共 62（appointment 49）；重建後兩路 api-docs 的 servers 皆為 `/`，Gateway 與直連醫師查詢皆 200、排班 totalElements=10。

## 階段 ③B 病人掛號流程 — 已完成並驗證（2026-12-31，尚未 commit／push）

### 已完成（僅 appointment-service 掛號流程）

- 暫時病人身分：建立／查自己／查單筆／查歷史／取消皆以 `X-Patient-Id` 標頭（正整數）模擬已登入病人，缺少／格式錯誤／≤0 回 400 `INVALID_PARAMETER`；patientId 不接受 body／query 傳入。**這只是第三階段 B 的本機 Demo 暫時身分，不是正式驗證**；第五階段必須改由 Keycloak JWT 的 `sub` 對應 `Patient.keycloakSubject` 再取得 patientId，前端傳來的 patientId 不可信任。Code 註解、Swagger、README、本檔皆已明示；appointment-service 不跨庫查 patient-service、不建跨庫外鍵，也不驗證 patientId 是否存在於 `patient_db`（第五階段登入對應時處理）。
- 端點（皆 `/api/v1` 經 Gateway、統一 `ApiResponse`）：`POST /appointments`（201，`@Valid` 只收 `scheduleSlotId`）、`GET /appointments/me`（status 白名單、page/size、sort 白名單 `bookedAt/slotDateSnapshot/startTimeSnapshot/id` 及分頁 metadata）、`GET /appointments/{id}`、`GET /appointments/{id}/history`（`changedAt,id` 升序）、`POST /appointments/{id}/cancel`（body 可省略）、`POST /appointments/{id}/check-in`、`POST /appointments/{id}/complete`（後兩者本階段不要求 Header、不驗角色，Swagger 已標明第五階段才限制 `RECEPTIONIST`／`DOCTOR`，第四／五階段再查負責醫師）。
- 建立預約交易（同一交易：檢查→扣名額→建預約→建首筆歷史，任一步失敗全部 rollback）：順序為排班不存在 404 `SCHEDULE_SLOT_NOT_FOUND`、非 `OPEN`／醫師停用／科別停用 409 `SCHEDULE_SLOT_NOT_BOOKABLE`、開始時間 ≤ Asia/Taipei 現在 409 `SCHEDULE_SLOT_ALREADY_STARTED`、同病人同排班已有 `BOOKED`／`CHECKED_IN` 409 `DUPLICATE_APPOINTMENT`（已取消可重掛）、額滿 409 `SCHEDULE_SLOT_FULL`（不建預約／歷史、不改名額）；成功 `reservedCount+1`、狀態 `BOOKED`、保存科別／醫師／日期／起訖時間快照、`bookedAt` 與首筆歷史（`fromStatus=null`、`changedBy=PATIENT:{patientId}`）同用注入的 Asia/Taipei `Clock`。
- 狀態機只允許 `BOOKED → CHECKED_IN → COMPLETED`、`BOOKED → CANCELLED`，其餘回 409 `INVALID_APPOINTMENT_STATUS`。取消同交易改狀態、寫 `cancelledAt`、`reservedCount-1`（已為 0 時維持 0 並 WARN，不假裝資料正常）、寫歷史 `changedBy=PATIENT:{patientId}`，重複取消不重複回補；報到歷史 `RECEPTIONIST`；完成歷史 `DOCTOR:{doctorId}`（doctorId 取自排班醫師）；`reason` 去前後空白、空白存 null、>500 字回 400。`ScheduleSlot.reserve()/release()` 與 `Appointment.cancel()/checkIn()/complete()` 保護名額與狀態（無任意 public setter）；建立／取消／報到／完成皆在 Service 交易邊界，Controller 只綁參數（含標頭解析）不含商規、DTO 不回傳 Entity；查自己／單筆以 EntityGraph 一次帶出 `scheduleSlot`、歷史只載歷史列（不逐筆載 Appointment 其他關聯）。
- 例外：新增 `ForbiddenException`（403 `FORBIDDEN`，不回預約內容）與 `ConflictException`（409）；全域處理新增 403、409、缺少標頭 400 及樂觀鎖衝突（`ObjectOptimisticLockingFailureException`／`OptimisticLockException`）→ 409 `BOOKING_CONFLICT`，不回 500、不洩漏 SQL／stack trace。`400/403/404/409` 皆統一 `ApiResponse`（`success=false`、code、message）。本階段以既有 `@Version` 樂觀鎖為主，多人搶最後名額的併發測試與鎖定策略定案留待第四階段，本階段不宣稱已完成第四階段。
- 未做：櫃台建立／調整排班、醫師查自己診次、櫃台當日報到清單（第三階段 C）、Keycloak／GitHub 登入、RabbitMQ、Spring AI、前端；報到／完成本階段未驗角色與負責醫師歸屬（第四／五階段）。

### 已驗證

- `mvn test`：BUILD SUCCESS，共 120 測試（appointment 107：命令服務單元 24、病人查詢單元 11、MockMvc 14、真實 JPA 整合 8、既有查詢／Repository／種子／OpenAPI 等 50；patient 11、gateway 1、health-ai 1），全 H2／mock、不依賴外部服務，時間測試用固定 Clock。新增內容涵蓋：建立成功快照／歷史／名額、404、不可掛號三態、已開始、額滿無副作用、重複掛號只扣一次、取消後重掛、DTO 與 `X-Patient-Id` 各種不合法值、本人清單／status／分頁／預設排序／非法參數、單筆與歷史的 403／404、取消回補與重複取消不回補、報到／完成歷史 `changedBy`、非法轉移、`reason` 500 字與空白 null、樂觀鎖 409 `BOOKING_CONFLICT` 無洩漏。
- `docker compose up --build -d`（Gateway 預設 18080、容器內 8080，未覆寫 port）：8 容器 healthy，`http://localhost:18080/actuator/health` 為 UP。僅操作本專案 Compose（`down` 保留 Volume、未 `-v`），未動本機 8080 的課程 Keycloak。
- 經 Gateway 驗證（`X-Patient-Id: 1`）：從排班清單選 `scheduleSlotId=35`（2026-12-31 09:00、capacity=10、reservedCount 0→建立後 1→取消後回到 0，remainingCount 10→9→10）建立預約 `appointmentId=1`（HTTP 201、`BOOKED`、內科／Demo Dr. Wang 快照正確），`/me` 查得到、`X-Patient-Id: 2` 查單筆回 403 且無預約內容；取消成功（`CANCELLED`、`cancelledAt` 有值、reason 以 shell 編碼相容的 ASCII `demo-cancel` 傳入，中文 reason 已由自動化測試覆蓋），重複取消回 409 且名額不變；歷史 2 筆（`BOOKED`／`CANCELLED`）順序正確。另建 `appointmentId=2`（`scheduleSlotId=32`，驗證前 reservedCount=0／remainingCount=10，驗證後 1／9）依序 check-in（`RECEPTIONIST`）、complete（`DOCTOR:1`）成功，3 筆歷史順序與 `changedBy` 正確；此筆已完成預約與名額保留在 Docker MySQL Volume（未刪資料、未 `down -v`），`appointmentId=1` 的已取消預約亦同。
- Swagger：經 Gateway `http://localhost:18080/swagger-ui.html` 可開啟（200），OpenAPI `servers` 仍為相對路徑 `/`，未產生 Docker 內部主機名稱；文件含本階段 7 支掛號端點與暫時身分說明。
- 驗證後已 `docker compose down`（保留 Volume，未 `-v`）。`docs/backlogs.md` 僅勾選第三階段 B 項目（掛號、查自己預約、取消回補、報到、完成、狀態機、寫入 DTO 與 `@Valid`、測試與 Swagger），第三階段 C 項目與第四階段併發／水平越權驗收未勾選。

### 下一步

第三階段 C（櫃台建立／調整排班、醫師診次清單、櫃台當日報到清單）。開始前請先確認並 Git commit 本階段成果（本次未自行 commit／push）。

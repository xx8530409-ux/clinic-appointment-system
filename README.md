# 診所預約與看診管理系統（Clinic Appointment Management System）

診所預約與看診管理微服務後端。目前已完成第一階段微服務骨架、第二階段資料層、第三階段 A 的唯讀查詢 API（科別、醫師、排班清單與單一排班），以及第三階段 B 的病人掛號流程（建立預約、查自己的預約與歷史、取消並回補名額、櫃台報到、醫師完成看診，含統一回應、DTO、`@Valid` 與 Swagger UI），包含科別、醫師、排班、預約、病人與提醒紀錄的資料模型、Repository、測試與種子資料。
櫃台建立／調整排班、醫師診次清單與櫃台當日報到清單（第三階段 C）、Keycloak 整合、RabbitMQ 消費與 Spring AI 功能將於後續階段完成（見 `docs/backlogs.md`）。

## 系統架構

目前狀態：

- 第一階段微服務骨架、第二階段資料層、第三階段 A 查詢 API 與第三階段 B 掛號流程已完成。
- 實線代表目前已完成的骨架／資料層／查詢 API 與病人掛號流程連接。
- 虛線代表後續階段才接入的 Keycloak、RabbitMQ、Chroma 與 Spring AI。
- 登入、提醒消費與 AI 功能尚未完成，圖中虛線僅為後續階段的規劃連接，未寫成已完成。

```mermaid
flowchart LR
    User[使用者<br/>病人／櫃台／醫師] -->|HTTP| Gateway[API Gateway<br/>:18080]
    User -.->|登入取得 Token| Keycloak[Keycloak<br/>:8088]
    Gateway -.->|JWT 驗證| Keycloak
    Gateway -->|查排班／預約| Appointment[appointment-service<br/>:8081<br/>科別／醫師／排班／預約]
    Gateway -->|病人／提醒| Patient[patient-service<br/>:8082<br/>病人資料／提醒紀錄]
    Gateway -->|衛教問答| HealthAI[health-ai-service<br/>:8083<br/>衛教問答／科別建議]
    Appointment -->|JPA| AppointmentDB[(MySQL<br/>appointment_db)]
    Patient -->|JPA| PatientDB[(MySQL<br/>patient_db)]
    Appointment -.->|預約建立／取消事件| RabbitMQ[RabbitMQ<br/>提醒／重試／DLQ]
    RabbitMQ -.->|消費事件| Patient
    HealthAI -.->|RAG 檢索| Chroma[(Chroma<br/>衛教文件向量)]
    HealthAI -.->|Prompt| Model[AI 模型<br/>Spring AI]
```

## 前置需求

- JDK 21
- Maven 3.9+
- Docker 與 Docker Compose

## 啟動

```bash
cp .env.example .env        # Windows PowerShell: Copy-Item .env.example .env
docker compose up --build
```

`.env` 內的預設值僅供本機開發展示，請勿將 `.env` commit。

MySQL 對外（host）連接埠預設為 **13306**，容器內部仍使用 **3306**，
避免與本機既有 MySQL 的 3306 衝突。若 13306 也被占用，可在 `.env` 修改 `MYSQL_PORT`。

### 既有 MySQL Volume 的帳號遷移（不刪除資料）

MySQL 初始化腳本只在 Volume 首次建立時自動執行。既有 Volume 若尚未建立
`appointment_user`／`patient_user`，先啟動 MySQL 並手動重跑初始化腳本
（腳本為冪等，會建立／同步帳號與權限，並移除舊的共用 `clinic` 帳號）：

```bash
docker compose up -d mysql
docker compose exec mysql bash /docker-entrypoint-initdb.d/01-create-databases.sh
docker compose up --build -d
```

帳號與權限：`appointment_user` 僅可存取 `appointment_db`（密碼由
`APPOINTMENT_DB_PASSWORD` 提供）、`patient_user` 僅可存取 `patient_db`
（密碼由 `PATIENT_DB_PASSWORD` 提供）。之後若修改 `.env` 內的 DB 密碼，
重跑上述腳本即可同步到既有 Volume。

## 服務與 Port

| 服務 | Host Port | 健康檢查 |
|---|---|---|
| API Gateway | 18080（容器內 8080） | `curl http://localhost:18080/actuator/health` |
| appointment-service（科別／醫師／排班／預約） | 8081 | `curl http://localhost:8081/actuator/health` |
| patient-service | 8082 | `curl http://localhost:8082/actuator/health` |
| health-ai-service | 8083 | `curl http://localhost:8083/actuator/health` |
| MySQL 8.4 | 13306（容器內 3306） | schema：`appointment_db`、`patient_db`；帳號依服務隔離（見上方遷移說明） |
| RabbitMQ | 5672 / 管理頁 15672 | 階段 ⑤ 才接入程式 |
| Chroma | 8000 | 階段 ⑥ 才接入程式 |
| Keycloak | 8088（容器內 8080） | 階段 ⑤ 才接入程式 |

## 查詢 API（第三階段 A，已完成）

唯讀端點（統一回應格式，錯誤含錯誤碼）：

- `GET /api/v1/departments`：僅啟用中科別。
- `GET /api/v1/doctors?departmentId=`：醫師清單，可依科別篩選。
- `GET /api/v1/schedule-slots?departmentId=&doctorId=&date=&page=&size=&sort=`：今天以後 `OPEN` 排班分頁清單，含剩餘名額。
- `GET /api/v1/schedule-slots/{id}`：單一排班時段。

Swagger UI：appointment-service 直連 `http://localhost:8081/swagger-ui.html`，或經 API Gateway `http://localhost:18080/swagger-ui.html`。本機 8080 由課程既有的 Keycloak 容器使用，因此本專案 Gateway 預設對外埠為 18080（容器內仍為 8080），可在 `.env` 以 `API_GATEWAY_PORT` 調整。

## 病人掛號流程（第三階段 B，已完成）

> **暫時病人身分警告：** Keycloak 尚未接入（第五階段）。本階段需要病人身分的端點一律以 HTTP Header `X-Patient-Id` 臨時模擬已登入病人（例如 `X-Patient-Id: 1`，必須為正整數）——**這只是第三階段 B 的本機 Demo 暫時身分，不是正式驗證**。第五階段必須改由 Keycloak JWT 的 `sub` 對應 `Patient.keycloakSubject`，再取得 patientId；前端傳來的 patientId（body／query）不可信任，本階段不接受也不使用。本階段不跨資料庫查 patient-service、不驗證 patientId 是否存在於 `patient_db`（第五階段登入對應時處理），appointment-service 也不建立跨庫外鍵。

端點（皆 `/api/v1`，經 Gateway，統一回應格式）：

- `POST /api/v1/appointments`（Header `X-Patient-Id`）：對指定排班掛號，body 只需 `{"scheduleSlotId": 1}`，成功回 HTTP 201。排班不存在 404；非 `OPEN`／醫師或科別停用、已開始、重複掛號（同病人同排班已有 `BOOKED`／`CHECKED_IN`）、額滿皆回 409（錯誤碼分別為 `SCHEDULE_SLOT_NOT_BOOKABLE`、`SCHEDULE_SLOT_ALREADY_STARTED`、`DUPLICATE_APPOINTMENT`、`SCHEDULE_SLOT_FULL`）；併發衝突回 409 `BOOKING_CONFLICT`。掛號在同一交易內扣名額、建立預約（含科別/醫師/日期時間快照）與第一筆歷史（`fromStatus=null`、`changedBy=PATIENT:{patientId}`）。
- `GET /api/v1/appointments/me?status=&page=&size=&sort=`（Header `X-Patient-Id`）：只回本人預約；`status` 可省略，只允許 `BOOKED`／`CHECKED_IN`／`COMPLETED`／`CANCELLED`；`page` 從 0 開始、`size` 預設 20 最大 100；`sort` 只允許 `bookedAt`、`slotDateSnapshot`、`startTimeSnapshot`、`id`（格式 `field[,asc|desc]`、`​;` 分隔多欄位），預設依 `slotDateSnapshot、startTimeSnapshot、id` 升序。
- `GET /api/v1/appointments/{id}`（Header `X-Patient-Id`）：查單一本人預約；不存在 404 `APPOINTMENT_NOT_FOUND`，不是本人回 403 `FORBIDDEN` 且不回傳內容。
- `GET /api/v1/appointments/{id}/history`（Header `X-Patient-Id`）：依 `changedAt、id` 由舊到新回傳狀態歷史；不存在 404、不是本人 403。
- `POST /api/v1/appointments/{id}/cancel`（Header `X-Patient-Id`，body 可省略或 `{"reason": "臨時有事"}`）：只有本人且 `BOOKED` 可取消；成功改 `CANCELLED`、寫 `cancelledAt`、排班名額回補 1 並寫歷史（`changedBy=PATIENT:{patientId}`）；不是本人 403；重複取消／已報到／已完成回 409 `INVALID_APPOINTMENT_STATUS` 且不重複回補名額。
- `POST /api/v1/appointments/{id}/check-in`（body 可省略或含 `reason`）：櫃台報到，`BOOKED → CHECKED_IN`，歷史 `changedBy=RECEPTIONIST`；其餘狀態回 409。本階段尚未接角色權限、不要求 Header，**第五階段才限制 RECEPTIONIST**。
- `POST /api/v1/appointments/{id}/complete`（body 可省略或含 `reason`）：醫師完成，`CHECKED_IN → COMPLETED`，歷史 `changedBy=DOCTOR:{doctorId}`（doctorId 取自預約排班的醫師）；其餘狀態回 409。本階段尚未接角色權限、不要求 Header，**第五階段才限制 DOCTOR，第四／五階段再檢查是否為負責醫師**。

狀態只允許 `BOOKED → CHECKED_IN → COMPLETED` 與 `BOOKED → CANCELLED`，其他轉移一律回 HTTP 409 `INVALID_APPOINTMENT_STATUS`；`reason` 去除前後空白、空白視為未填（null），超過 500 字回 HTTP 400。名額由排班 `reservedCount`／`capacity` 與 `@Version` 樂觀鎖保護（樂觀鎖衝突回 409 `BOOKING_CONFLICT`）；多人搶最後名額的併發測試與鎖定定案留待第四階段。

範例（經 Gateway）：

```bash
curl -i -X POST http://localhost:18080/api/v1/appointments \
  -H "X-Patient-Id: 1" -H "Content-Type: application/json" \
  -d '{"scheduleSlotId": 1}'
curl http://localhost:18080/api/v1/appointments/me -H "X-Patient-Id: 1"
curl -X POST http://localhost:18080/api/v1/appointments/1/cancel \
  -H "X-Patient-Id: 1" -H "Content-Type: application/json" -d '{"reason":"臨時有事"}'
```

## 種子資料（local／docker，冪等）

啟動時自動建立明顯示範資料，可重複執行不重複建立（test profile 不執行）：

- appointment-service：3 科別（家醫科`FAMILY`、內科`IM`、皮膚科`DERM`）、每科 1 位示範醫師、共 10 個未來 7 天內的 `OPEN` 排班（含 1 個容量 1 的時段供後續 Demo，`reservedCount` 皆 0、不建立假預約）。排班日期以執行當天（Asia/Taipei）相對計算；若已有任何未來 `OPEN` 排班，種子整批略過排班建立，跨天重啟不會累積。
- patient-service：2 位示範病人（`demo-patient-1@example.com`、`demo-patient-2@example.com`，`keycloakSubject` 為空、未綁定帳號）；不建立 ReminderLog。

停用方式：在環境變數設定 `SEED_ENABLED=false` 後再啟動（或 local 執行時加 `--app.seed.enabled=false`）。

### 既有 patient_db 的欄位遷移（phone／birthDate／gender）

`patient.phone`、`patient.birth_date` 已改為 NOT NULL、`gender` 僅剩
`FEMALE/MALE/NEUTRAL`。Hibernate `update` 不保證收緊既有欄位，既有 Volume
請啟動 MySQL 後執行可重複的遷移 SQL（先以假資料補缺值、OTHER/UNKNOWN 改
NEUTRAL，再 ALTER 欄位；不刪除資料）：

```bash
docker compose up -d mysql
docker compose exec -T mysql sh -c 'mysql -upatient_user -p"$PATIENT_DB_PASSWORD" patient_db' \
  < docker/mysql/migration/02-patient-phone-birthdate-gender.sql
```

（Windows PowerShell 可用 `Get-Content docker/mysql/migration/02-patient-phone-birthdate-gender.sql | docker compose exec -T mysql sh -c 'mysql -upatient_user -p"$PATIENT_DB_PASSWORD" patient_db'`。）

## 停止

```bash
docker compose down        # 停止，保留 MySQL/Chroma Volume 資料
docker compose down -v     # 停止並刪除 Volume（資料清空，慎用）
```

## 本機建置與測試（不需外部服務）

```bash
mvn test
```

測試使用 `test` profile（appointment／patient 用 H2 記憶體DB），
不依賴外部 MySQL、RabbitMQ、Chroma 或 Keycloak。

## Profiles

| Profile | 用途 |
|---|---|
| 預設（local） | 本機開發，服務連 `localhost` 基礎設施 |
| `docker` | Docker Compose，服務以 Compose 服務名稱互連 |
| `test` | 測試，H2 或無外部依賴 |

## 文件

- 規格：`docs/project-spec.md`
- 工作清單：`docs/backlogs.md`
- 架構取捨：`docs/architecture.md`
- 進度：`docs/PROGRESS.md`

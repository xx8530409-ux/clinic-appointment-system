# 診所預約與看診管理系統（Clinic Appointment Management System）

診所預約與看診管理微服務後端。目前已完成第一階段微服務骨架與第二階段資料層，包含科別、醫師、排班、預約、病人與提醒紀錄的資料模型、Repository、測試與種子資料。
業務 API、Keycloak 整合、RabbitMQ 消費與 Spring AI 功能將於後續階段完成（見 `docs/backlogs.md`）。

## 系統架構

目前狀態：

- 第一階段微服務骨架與第二階段資料層已完成。
- 實線代表目前已完成的骨架／資料層連接。
- 虛線代表後續階段才接入的 Keycloak、RabbitMQ、Chroma 與 Spring AI。
- 業務 API、登入、提醒消費與 AI 功能尚未完成，圖中虛線僅為後續階段的規劃連接，未寫成已完成。

```mermaid
flowchart LR
    User[使用者<br/>病人／櫃台／醫師] -->|HTTP| Gateway[API Gateway<br/>:8080]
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
| API Gateway | 8080 | `curl http://localhost:8080/actuator/health` |
| appointment-service（科別／醫師／排班／預約） | 8081 | `curl http://localhost:8081/actuator/health` |
| patient-service | 8082 | `curl http://localhost:8082/actuator/health` |
| health-ai-service | 8083 | `curl http://localhost:8083/actuator/health` |
| MySQL 8.4 | 13306（容器內 3306） | schema：`appointment_db`、`patient_db`；帳號依服務隔離（見上方遷移說明） |
| RabbitMQ | 5672 / 管理頁 15672 | 階段 ⑤ 才接入程式 |
| Chroma | 8000 | 階段 ⑥ 才接入程式 |
| Keycloak | 8088（容器內 8080） | 階段 ⑤ 才接入程式 |

## 種子資料（local／docker，冪等）

啟動時自動建立明顯示範資料，可重複執行不重複建立（test profile 不執行）：

- appointment-service：3 科別（家醫科`FAMILY`、內科`IM`、皮膚科`DERM`）、每科 1 位示範醫師、共 10 個未來 7 天內的 `OPEN` 排班（含 1 個容量 1 的時段供後續 Demo，`reservedCount` 皆 0、不建立假預約）。排班日期以執行當天相對計算，同日重啟不重複。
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

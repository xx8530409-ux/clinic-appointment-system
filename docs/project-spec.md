# 診所預約與看診管理系統 — 專案開發規格

> 給 AI 的工作方式：先完整讀完本規格，但**一次只做一個階段**。每階段完成後實際跑測試或啟動驗證，簡短回報檔案、指令、結果與問題，更新 `docs/PROGRESS.md`，然後停下來等我確認。不要一次完成整個專案，也不要貼出完整程式碼或完整 log。

---

## 1. 專案總覽

| 項目 | 內容 |
|---|---|
| 專案名稱 | 診所預約與看診管理系統（Clinic Appointment Management System） |
| 類型 | 微服務 RESTful 後端系統 |
| 核心技術 | Java 21、Spring Boot 4.1.1、Spring Data JPA、Keycloak、RabbitMQ、Spring AI、Chroma、Bean Validation、SpringDoc、JUnit + Mockito、Docker Compose |
| 三個業務服務 | 預約（Appointment）、病人（Patient）、衛教 AI（Health AI） |
| 交付目標 | 可一鍵啟動、可展示、可驗收，能清楚說明架構取捨 |

### 開發成果定義

- 病人能查排班、掛號、取消自己的預約；櫃台能報到；醫師能完成看診。
- 最後一個名額被多人同時搶時，只能一人成功，不能超額掛號。
- 病人不能查看或操作別人的預約，水平越權回傳 `403`。
- AI 參與業務：衛教 RAG、結構化科別建議、唯讀 Function Calling；AI 不診斷、不建議用藥，失敗時降級。
- `docker compose up --build` 能一鍵啟動，資料以 Volume 保存。

### 先不做

付款、健保申報、完整病歷、處方、真的寄簡訊／Email、前端、Kubernetes、Redis。Demo 以 Swagger UI 為主。

---

## 2. 技術棧與對應能力

| 領域 | 技術重點 |
|---|---|
| 專案建置 | Maven Monorepo；每個服務可獨立建置與啟動 |
| 程式語言 | JDK 21 |
| Spring 核心 | Spring Boot 4.1.1、三層架構、IoC / DI、Actuator、優雅關機 |
| Web 層 | Spring MVC、RESTful API、統一回應與錯誤格式 |
| 資料存取 | Spring Data JPA、關聯映射、分頁排序、交易、Auditing、鎖定名額 |
| 資料庫 | 測試 H2；Docker 環境 MySQL 8.4；每個服務使用自己的 schema |
| 安全 | Keycloak Authorization Server；API 為 OAuth2 Resource Server；服務間 Client Credentials；GitHub 第三方登入 |
| 微服務 | API Gateway、RabbitMQ 異步事件、Docker Compose 服務名稱連線 |
| AI | Spring AI Chat、PromptTemplate、Structured Output、Function Calling、RAG、Chroma |
| 品質 | DTO、Bean Validation、全域例外處理、SpringDoc、Mockito、MockMvc、`@DataJpaTest`、JaCoCo 60% |
| 部署 | Multi-stage Dockerfile、Docker Compose、healthcheck、Volume、`.env.example` |

版本原則：新增依賴前先確認與 Spring Boot 4.1.1 相容。版本不相容就停下來回報，不要自行降版或換框架。真實密碼、API Key、client secret 不得寫入程式碼或 commit。

---

## 3. 開發流程（AI 依序執行）

### Phase A — 先確認設計

1. 確認三個服務的邊界、角色、主流程與不做範圍。
2. 確認 API、Entity、資料表與跨服務識別碼。
3. 禁止跨服務直接讀寫別人的資料庫。

### Phase B — 分階段實作

| 階段 | 內容 | 驗收方式 |
|---|---|---|
| ① 骨架 | Monorepo、3 個服務、Gateway、Compose、healthcheck | Compose 啟動後所有服務 healthy |
| ② 資料 | Entity、Repository、關聯、種子資料、MySQL schema | Repository、關聯與分頁測試通過 |
| ③ 業務 | 查排班、掛號、取消、報到、完成、狀態機 | Service 與 MockMvc 測試通過 |
| ④ 亮點 | 併發搶掛、水平越權 | 只有一人成功；換 ID 回 `403` |
| ⑤ 安全／異步 | Keycloak、GitHub 登入、RabbitMQ 提醒 | 無 Token 回 `401`；事件成功消費，失敗重試後進 DLQ |
| ⑥ AI | 科別建議、衛教 RAG、Function Calling、降級 | 回答附來源；AI 失敗回固定降級訊息 |

每完成一階段就跑測試並回報，確認無誤再往上疊。不得一次產生全部服務後才第一次編譯。

### Phase C — 測試、文件與交付

1. 補齊 Service 測試，覆蓋率目標 60%，不以 getter／setter 測試湊數字。
2. 完成 README、`docs/architecture.md`、`docs/rag-eval.md`。
3. 在乾淨環境執行 Docker Compose，演練 15 分鐘 Demo。

---

## 4. 服務拆分與資料設計

| 服務 | 職責 | 自己的資料 |
|---|---|---|
| `appointment-service` | 科別、醫師、排班、名額、掛號、取消、報到、完成、發布預約事件 | `department`、`doctor`、`schedule_slot`、`appointment`、`appointment_history` |
| `patient-service` | 病人基本資料、Keycloak 帳號對應、提醒紀錄 | `patient`、`reminder_log` |
| `health-ai-service` | 衛教 RAG、科別建議、唯讀查詢工具 | 衛教文件索引存於 Chroma |

取捨理由：

- **排班和預約放一起**：扣名額與建立預約要一起成功、一起失敗，同一交易最簡單，不必跨服務補償。
- **病人獨立**：提醒是異步的，掛號成功不用等通知，透過 RabbitMQ 接收事件。
- **AI 獨立**：模型可能逾時或失敗，不該拖垮掛號主流程。
- 不硬加 CQRS、Eureka、Kubernetes；Compose 內以服務名稱連線。

```text
Department 1 ──< N Doctor
Doctor     1 ──< N ScheduleSlot
ScheduleSlot 1 ──< N Appointment
Appointment 1 ──< N AppointmentHistory
Patient    1 ──< N ReminderLog
```

病人與預約跨服務只保存 `patientId`，不建跨庫外鍵。預約保存醫師、科別、日期時間快照，避免排班異動影響歷史預約。主要 Entity 需有 `createdAt`、`updatedAt` Auditing 欄位。

---

## 5. API 設計（端點規劃）

所有對外 API 經 API Gateway，路徑使用 `/api/v1` 前綴。回應使用統一 `ApiResponse`，列表包含分頁 metadata。

### 排班與預約 Appointment

```text
GET    /api/v1/departments
GET    /api/v1/doctors?departmentId=
GET    /api/v1/schedule-slots?departmentId=&doctorId=&date=&page=&size=&sort=
GET    /api/v1/schedule-slots/{id}
POST   /api/v1/schedule-slots                 # RECEPTIONIST
PUT    /api/v1/schedule-slots/{id}            # RECEPTIONIST
POST   /api/v1/appointments                    # PATIENT 建立自己的預約
GET    /api/v1/appointments/me                 # PATIENT 查自己的預約
GET    /api/v1/appointments/{id}               # 本人、負責醫師或櫃台
POST   /api/v1/appointments/{id}/cancel        # PATIENT 本人或 RECEPTIONIST
POST   /api/v1/appointments/{id}/check-in      # RECEPTIONIST
POST   /api/v1/appointments/{id}/complete      # DOCTOR
GET    /api/v1/doctors/me/appointments?date=   # DOCTOR 查自己的診次
GET    /api/v1/reception/appointments?date=    # RECEPTIONIST 查當日報到清單
```

### 病人 Patient

```text
GET    /api/v1/patients/me
PUT    /api/v1/patients/me
GET    /api/v1/patients/{id}                   # RECEPTIONIST 或本人
```

### 衛教 AI Health AI

```text
POST   /api/v1/health-ai/department-suggestion # Structured Output 科別建議
POST   /api/v1/health-ai/ask                   # RAG 衛教問答，附來源
POST   /api/v1/health-ai/chat                  # Function Calling 唯讀查詢
```

---

## 6. 模組規格（交付內容）

### 6.1 預約模組 Appointment（含排班）

**功能需求**

- 查詢科別、醫師、排班，支援分頁排序，顯示容量、已保留與剩餘名額。
- 櫃台可建立或調整未來排班；已有人掛號的時段不得任意刪除。
- 病人建立、查詢、取消自己的預約；櫃台報到；醫師完成看診。
- 狀態只允許 `BOOKED -> CHECKED_IN -> COMPLETED`、`BOOKED -> CANCELLED`。
- 非法狀態轉移回傳明確錯誤碼與 `409`，不回 `500`。
- 每次狀態轉移寫入 `appointment_history`。

**須包含**

- DTO、Bean Validation、SpringDoc。
- 查詢避免 N+1，必要時使用 `JOIN FETCH` 或 EntityGraph。
- 名額扣減使用悲觀鎖，或樂觀鎖 `@Version` 加有限重試；選一種並在架構文件說明。
- 併發測試：容量只剩 1 時多人同時掛號，只有 1 人成功，其餘回 `409`。

**實作亮點 — 掛號交易**

```text
驗證病人身分
  -> 鎖定排班時段，檢查剩餘名額
  -> 扣名額 + 建立 BOOKED 預約與歷史紀錄（同一交易）
  -> 交易提交後發布 AppointmentBooked 事件
  -> 回傳預約 DTO
```

取消預約要在同一交易回補名額；重複取消不得重複回補。名額不足不建立預約，回傳 `409`。

### 6.2 病人模組 Patient

**功能需求**

- 病人查詢與更新自己的基本資料。
- 第一次以 Keycloak／GitHub 登入時，依 Token subject 建立或對應本地病人資料。
- 接收 RabbitMQ 預約事件，建立提醒紀錄；不真的寄送簡訊或 Email。

**須包含**

- DTO、Bean Validation、SpringDoc。
- 消費者冪等：同一事件重送不得建立重複提醒。
- 暫時失敗有限重試；超過次數進 DLQ 並留下 log。

### 6.3 衛教 AI 模組 Health AI

**功能需求**

- 依症狀描述提供結構化科別建議，不做診斷、不建議用藥。
- 使用衛教文件 RAG 回答問題，附來源。
- Function Calling 只能唯讀查詢排班或自己的預約，不能代替病人掛號或取消。
- AI 逾時、無資料或服務失敗時，回傳固定降級訊息與人工櫃台建議。

**須包含**

- PromptTemplate、Structured Output、Function Calling、Chroma 持久化。
- `docs/rag-eval.md` 至少 5 組有／無 RAG 回答比較。
- AI 失敗與降級測試。

---

## 7. 安全與品質

### 7.1 Keycloak 授權規則

- Keycloak 是 Authorization Server；三個 API 是 Resource Server。
- 角色：`PATIENT`、`DOCTOR`、`RECEPTIONIST`。
- 無 Token 或 Token 無效回 `401`；角色或資料歸屬不符回 `403`。
- 病人只能操作自己的資料；醫師只能完成自己的診次；櫃台負責排班與報到。
- 服務間呼叫使用 Client Credentials；至少支援 GitHub 第三方登入。

### 7.2 測試與文件

| 層 | 測試方式 |
|---|---|
| Service 業務邏輯 | JUnit + Mockito |
| Repository | `@DataJpaTest` |
| Controller | MockMvc |
| API 文件 | SpringDoc / Swagger UI |
| 覆蓋率 | JaCoCo 目標 60% |

---

## 8. 交付前檢查清單（Code Review）

- ☑ **分層職責** — Controller 不含業務邏輯、Repository 不含商規。
- ☑ **DTO 分離** — API 不直接回傳 Entity。
- ☑ **N+1 檢查** — 列表查詢用 `JOIN FETCH` 或 EntityGraph。
- ☑ **交易邊界** — 寫入在 Service、查詢加 `readOnly`。
- ☑ **一致性** — 回應／錯誤格式、命名、狀態碼統一。
- ☑ **安全與測試** — 敏感操作有授權，關鍵邏輯有測試。
- ☑ **部署** — Compose 一鍵啟動、healthcheck、Volume、`.env.example`。
- ☑ **文件** — README、架構取捨、RAG 評估、Demo 步驟。

---

## 9. 驗收標準

| # | 要求 | 說明 |
|---|---|---|
| 1 | 三個業務服務 | 預約、病人、衛教 AI，邊界與取捨說得清楚 |
| 2 | 診所主流程 | 查排班、掛號、取消、報到、完成 |
| 3 | 一致性與權限 | 併發不超額、水平越權回 `403` |
| 4 | 安全 | Keycloak、角色、Client Credentials、GitHub 登入 |
| 5 | 異步事件 | RabbitMQ、有限重試、DLQ、冪等 |
| 6 | AI 整合 | Chat、PromptTemplate、Structured Output、Function Calling、RAG、降級 |
| 7 | 品質 | DTO、驗證、例外處理、SpringDoc、測試覆蓋率 60% |
| 8 | 部署與文件 | Docker Compose 一鍵啟動、README、架構與 RAG 文件 |

全部到位，並能用 Swagger UI 完成 15 分鐘 Demo，才算完成驗收。

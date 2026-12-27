# 架構說明（階段 ① 初版）

> 本文件只記錄目前已決定的邊界與取捨。業務 Entity／API、Keycloak、
> RabbitMQ 與 Spring AI 尚未實作，見 `docs/backlogs.md` 分階段辦理。

## 服務邊界

| 服務 | 職責（目標） | 自己的資料（目標） | 階段 ① 現況 |
|---|---|---|---|
| `api-gateway` | 唯一對外入口，依路徑轉發至三個業務服務 | 無 | Gateway 路由已設定，Actuator health 正常 |
| `appointment-service` | 科別、醫師、排班、名額、掛號／取消／報到／完成、發布預約事件 | MySQL `appointment_db` | 最小可啟動應用程式，已連線 MySQL（尚未有 Entity） |
| `patient-service` | 病人基本資料、Keycloak 帳號對應、提醒紀錄 | MySQL `patient_db` | 最小可啟動應用程式，已連線 MySQL（尚未有 Entity） |
| `health-ai-service` | 衛教 RAG、科別建議、唯讀查詢工具 | Chroma 索引（階段 ⑥） | 最小可啟動應用程式，無關聯式資料庫 |

基礎設施（MySQL、RabbitMQ、Chroma、Keycloak）已在 Compose 中啟動，
但程式尚未與 RabbitMQ／Chroma／Keycloak 整合，分別屬階段 ⑤⑥。

## 取捨

- **排班併入 appointment-service，不另建 schedule-service**：
  扣名額與建立預約必須同一交易成功／失敗，同服務同交易最簡單，
  不必跨服務補償；排班查詢與預約資料亦同源，拆開只會增加分散交易成本。
- **patient-service 獨立**：提醒通知是異步流程，掛號成功不需等待通知。
  未來以 RabbitMQ 事件接收預約結果（階段 ⑤），且病人資料與預約資料
  關注點不同（身分對應、提醒紀錄），獨立部署互不拖累。
- **health-ai-service 獨立**：模型呼叫可能逾時或失敗，不應拖垮掛號主流程，
  並可獨立調整模型／向量庫設定與降級策略（階段 ⑥）。

## 資料隔離規則（尚未實作 Entity 時先定規則）

- 每個服務只存取自己的 schema，禁止跨服務直連他人資料庫。
- 病人與預約跨服務僅以 `patientId` 對應，不建立跨庫外鍵。
- 預約保存醫師／科別／日期時間快照，避免排班異動影響歷史預約（階段 ②）。

## 階段 ① 的技術取捨

- Spring Boot 4.1.1；Gateway 使用 Spring Cloud 2025.1.6 的
  `spring-cloud-starter-gateway-server-webflux`（該版以 Boot 4.0.x 為對齊版本，
  與 4.1.1 的相容性已由實際建置、測試與啟動驗證，見 `docs/PROGRESS.md`）。
- 未引入服務發現（Eureka 等）：Compose 內直接以服務名稱／環境變數設定路由。
- 未引入 Redis、Kubernetes、前端、付款、病歷等規格外項目。

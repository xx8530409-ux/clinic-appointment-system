# 診所預約與看診管理系統 — Backlogs

> 依 `docs/project-spec.md` 拆分的工作清單。一次只執行一個階段；完成後實際驗證、更新本檔勾選與 `docs/PROGRESS.md`，停下來等確認，不要跳階段。

## ① 骨架

- [x] 建立 Maven Monorepo 與父 `pom.xml`
- [x] 建立 `api-gateway`
- [x] 建立 `appointment-service` 最小可啟動應用程式
- [x] 建立 `patient-service` 最小可啟動應用程式
- [x] 建立 `health-ai-service` 最小可啟動應用程式
- [x] 三個業務服務加入 Actuator health endpoint
- [x] 每個 Spring Boot 服務建立 Multi-stage Dockerfile
- [x] 建立 Docker Compose：Gateway、三個業務服務、MySQL、RabbitMQ、Chroma、Keycloak
- [x] MySQL、Chroma 使用具名 Volume
- [x] 主要服務設定 healthcheck 與啟動相依順序
- [x] 建立 `.env.example`、`.gitignore`、`.dockerignore`
- [x] 建立 README 初版與 `docs/architecture.md` 初版
- [x] 實際執行建置與 `docker compose up --build`
- [x] 確認所有服務 healthy，更新 `docs/PROGRESS.md`

**驗收：** Docker Compose 可啟動，Gateway 與三個業務服務 health 正常。

## ② 資料

- [x] 設計 appointment-service Entity 與關聯
- [x] 設計 patient-service Entity 與關聯
- [x] 建立各服務 Repository
- [x] 加入 Auditing 欄位
- [x] 建立 MySQL schema 與種子資料
- [x] 完成 Repository、關聯與分頁排序測試

**驗收：** 資料關聯正確，Repository 測試通過，服務可連接各自 schema。

## ③ 業務

- [x] 查科別、醫師與排班 API（第三階段 A，唯讀查詢）
- [ ] 櫃台建立與調整排班 API
- [x] 病人掛號 API（第三階段 B）
- [x] 病人查自己的預約 API（第三階段 B）
- [x] 取消預約並回補名額（第三階段 B）
- [x] 櫃台報到 API（第三階段 B）
- [x] 醫師完成看診 API（第三階段 B）
- [ ] 醫師查自己的診次、櫃台查當日報到清單
- [x] 狀態機與非法轉移錯誤處理（第三階段 B）
- [x] DTO、Bean Validation、統一回應與全域例外處理（查詢範圍為第三階段 A；寫入 DTO 與 `@Valid` 已於第三階段 B 完成）
- [x] SpringDoc / Swagger UI（第三階段 A 查詢端點；第三階段 B 掛號端點）
- [x] Service 與 MockMvc 測試（第三階段 A 查詢範圍；第三階段 B 掛號範圍）

**驗收：** 查排班 → 掛號 → 報到 → 完成，以及取消流程都能跑通。

## ④ 亮點

- [ ] 最後一個名額的鎖定策略
- [ ] 多人同時搶最後名額的併發測試
- [ ] 病人只能操作自己的預約
- [ ] 醫師只能完成自己的診次
- [ ] 水平越權回傳 `403`
- [ ] 重複取消不得重複回補名額

**驗收：** 容量剩 1 時只有一人掛號成功；換別人的預約 ID 操作回 `403`。

## ⑤ 安全／異步

- [ ] Keycloak Realm、Client、User、Role 設定
- [ ] 三個 API 接 OAuth2 Resource Server
- [ ] `PATIENT`、`DOCTOR`、`RECEPTIONIST` 角色授權
- [ ] GitHub 第三方登入
- [ ] 服務間 Client Credentials
- [ ] 掛號成功發布 RabbitMQ 事件
- [ ] patient-service 消費事件並建立提醒紀錄
- [ ] 消費者冪等
- [ ] 有限重試與 DLQ
- [ ] 無 Token 回 `401`、權限不足回 `403` 的測試

**驗收：** 登入與角色權限正確；提醒事件可成功消費，失敗重試後進 DLQ。

## ⑥ AI

- [ ] Spring AI Chat 設定
- [ ] PromptTemplate
- [ ] Structured Output 科別建議
- [ ] 衛教文件切分、Embedding 與 Chroma 持久化
- [ ] RAG 衛教問答並附來源
- [ ] Function Calling 唯讀查詢排班或自己的預約
- [ ] AI 逾時、無資料或失敗時降級
- [ ] AI 不診斷、不建議用藥的安全邊界
- [ ] 完成 `docs/rag-eval.md` 至少 5 組比較
- [ ] AI 失敗與降級測試

**驗收：** 科別建議為結構化結果；RAG 回答附來源；AI 失敗時主流程不受影響。

## 交付

- [ ] 補齊測試，覆蓋率目標 60%
- [ ] 完成 README
- [ ] 完成 `docs/architecture.md`
- [ ] 完成 `docs/rag-eval.md`
- [ ] 乾淨環境執行 Docker Compose 驗證
- [ ] 演練 15 分鐘 Demo
- [ ] 確認 GitHub repo 與提交標籤

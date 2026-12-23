# 校園失物招領（CampusLostFound）

讓同學發布遺失或拾獲的物品、申請認領，並由管理者核對與登記交還的 Android App。

## 組成
- `app/`：Android App（Java）
- `server/`：共用資料的伺服器（Python、SQLite）
  - `server.py`：HTTP 與路由
  - `rules.py`：業務規則（權限、狀態轉換、檢核）
  - `database.py`：資料存取，所有 SQL 都在這裡
  - `shared.py`：共用的狀態與欄位定義，App 對應 `Status.java`、`ContactRule.java`

## 啟動伺服器
需要 Python 3.10 以上（可用 `python3 --version` 確認；版本較舊時，第一行改用 `python3.12` 等指令）。在專案根目錄的 Terminal 執行：

```
python3 -m venv server/.venv
server/.venv/bin/pip install -r server/requirements.txt
server/.venv/bin/python server/server.py --create-admin admin   # 只需第一次，密碼至少 8 字元
server/.venv/bin/python server/server.py
```

伺服器位址是 `127.0.0.1:8765`，模擬器用預設的 `http://10.0.2.2:8765` 就能連上。

## 展示資料
建立獨立的展示資料庫，內含各種狀態的虛構物品，不影響正式的 `campus.db`：

```
server/.venv/bin/python server/demo_data.py                      # 只需第一次，會請你設定管理者密碼
CAMPUS_DB=server/demo.db server/.venv/bin/python server/server.py
```

展示完按 `Ctrl+C` 停止，再用原本的指令啟動，即回到正式資料。

## 執行 App
用 Android Studio 開啟專案，選模擬器後按 Run。

## 操作流程
每台裝置是一個身分，不能認領自己發布的物品，所以示範需要兩台模擬器。

1. 拾獲者：「我撿到了物品」→ 發布拾獲物品。
2. 遺失者：「我遺失了物品」→ 查看物品詳情 → 申請認領。
3. 管理者：「管理者入口」登入 → 處理申請 → 核對通過。
4. 遺失者：「我的認領紀錄」查看領取方式。
5. 管理者：實際交還後按「確認交還」。

## 測試
```
server/.venv/bin/python server/test_api.py
```
App 的裝置測試在 `app/src/androidTest`，可在 Android Studio 中執行。

## 目前限制
- 沒有推播通知，需自行進入紀錄頁查看進度。
- 換手機或清除 App 資料後，原本的紀錄無法取回。
- 沒有限制大量發布。
- 正式上線需改用 HTTPS。

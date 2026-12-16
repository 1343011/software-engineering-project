# 校園失物招領（CampusLostFound）

讓同學發布遺失或拾獲的物品、申請認領，並由管理者核對與登記交還的 Android App。

## 組成
- `app/`：Android App（Java）
- `server/`：共用資料的伺服器（Python、SQLite）

## 啟動伺服器
需要 Python 3。在專案根目錄的 Terminal 執行：

```
python3 -m venv .venv
.venv/bin/pip install -r server/requirements.txt
.venv/bin/python server/server.py --create-admin admin   # 只需第一次，密碼至少 8 字元
.venv/bin/python server/server.py
```

伺服器位址是 `127.0.0.1:8765`，模擬器用預設的 `http://10.0.2.2:8765` 就能連上。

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
.venv/bin/python server/test_api.py
```
App 的裝置測試在 `app/src/androidTest`，可在 Android Studio 中執行。

## 目前限制
- 沒有推播通知，需自行進入紀錄頁查看進度。
- 換手機或清除 App 資料後，原本的紀錄無法取回。
- 沒有限制大量發布。
- 正式上線需改用 HTTPS。

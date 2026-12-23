"""建立展示用資料庫 server/demo.db（虛構資料，不影響 campus.db）。"""
import getpass, secrets
from pathlib import Path
import database, rules, server
from shared import READY, WAIT, now

HOUR = 3_600_000
CONTACT = "demo@example.test"

def seed(path, password):
    """各物品依正式流程產生，狀態與歷程和實際操作一致。"""
    path = Path(path)
    if path.exists():
        raise SystemExit(f"{path} 已存在；如要重建，請先自行刪除")
    database.DB = path
    database.init()
    with database.connect() as c:
        rules.add_user(c, "admin", password, "admin")
        manager = rules.login(c, {"username": "admin", "password": password}, "")["token"]
        finder, owner, other = (secrets.token_urlsafe(32) for _ in range(3))

        def post(user, url, **body):
            return server.route(c, "POST", url, body, token=user if user == manager else "", device=user)
        def item(user, kind, name, category, place, hours):
            custody = "已交至招領處 · 系辦公室" if kind == "拾獲" else ""
            return post(user, "/items", type=kind, name=name, category=category, place=place,
                        timeMillis=now() - hours * HOUR, custody=custody, contact=CONTACT)["id"]
        def claim(user, item_id, reason, lost_id=0):
            return post(user, "/claims", itemId=item_id, lostItemId=lost_id, contact=CONTACT, reason=reason)["id"]
        def approve(claim_id):
            post(manager, f"/admin/claims/{claim_id}/decide", approve=True, reason="特徵相符")

        # 待認領／尋找中
        item(finder, "拾獲", "黑色折傘", "雨具", "圖書館", 3)
        item(finder, "拾獲", "學生證（已遮蔽個資）", "證件", "學生活動中心", 20)
        item(owner, "遺失", "黑色雨傘", "雨具", "圖書館", 5)
        item(other, "遺失", "鑰匙圈", "其他", "教穡大樓", 30)
        # 審核中：兩筆申請，其中一筆關聯遺失公告
        case = item(finder, "拾獲", "深藍色筆袋", "文具", "教穡大樓", 26)
        lost_case = item(owner, "遺失", "藍色筆袋", "文具", "教穡大樓", 28)
        claim(owner, case, "拉鍊上有黃色吊飾", lost_case)
        claim(other, case, "裡面有兩支原子筆")
        # 待領取
        earbuds = item(finder, "拾獲", "白色耳機盒", "電子產品", "圖書館", 50)
        approve(claim(owner, earbuds, "盒蓋右下角有刮痕"))
        # 已領回／已找回
        coat = item(finder, "拾獲", "灰色外套", "衣物", "學生活動中心", 96)
        approve(claim(other, coat, "左邊口袋有面紙"))
        post(manager, f"/admin/items/{coat}/return", expected=READY, reason="已核對並當面交還")
        calculator = item(owner, "遺失", "工程計算機", "電子產品", "教穡大樓", 72)
        post(owner, f"/my/items/{calculator}/close")
        # 已下架
        bad = item(other, "拾獲", "測試公告", "其他", "其他", 120)
        post(manager, f"/admin/items/{bad}/withdraw", expected=WAIT, reason="非失物招領內容")
        rules.logout(c, manager)

if __name__ == "__main__":
    target = Path(__file__).parent / "demo.db"
    if target.exists():
        raise SystemExit(f"{target} 已存在；如要重建，請先自行刪除")
    password = getpass.getpass("設定展示用管理者 admin 的密碼（至少 8 字元）：")
    if not 8 <= len(password) <= 128:
        raise SystemExit("密碼須為 8 至 128 字元")
    seed(target, password)
    print(f"展示資料已建立：{target}")

"""共用定義：狀態、刊登類型與欄位。App 的對應定義在 Status.java，test_api.py 會核對兩邊一致。"""
import re, time

LOST, FOUND = "遺失", "拾獲"
# 物品狀態
WAIT, REVIEW, READY, DONE, WITHDRAWN = "待認領", "審核中", "待領取", "已領回", "已撤回"
# 認領申請狀態
REQUEST, APPROVED, REJECTED, CLOSED, CANCELLED = "待審核", "核對通過", "未通過", "已領取", "已結案"

# 所有人可見的物品欄位；保管方式與聯絡資料另外處理，只給本人與管理者。
ITEM_PUBLIC_FIELDS = ("id", "type", "name", "timeMillis", "place", "category", "status", "sourceLostId", "closedByFoundId")
ITEM_PRIVATE_FIELDS = ("custody", "contact")
CLAIM_DETAIL_FIELDS = ("appearance", "color", "brand", "specialMark", "lostTime", "lostPlace")

class ApiError(Exception):
    def __init__(self, status, message):
        super().__init__(message)
        self.status = status
        self.message = message

def fail(message, status=400):
    raise ApiError(status, message)

def now():
    return int(time.time() * 1000)

def text(body, key, required=False, limit=500):
    value = body.get(key, "")
    if value is None:
        value = ""
    if not isinstance(value, str):
        fail("欄位格式錯誤")
    value = value.strip()
    if (required and not value) or len(value) > limit:
        fail("欄位缺漏或過長：" + key)
    return value

def contact(body):
    """聯絡方式規則；須與 App 的 ContactRule.java 一致。"""
    value = text(body, "contact", True, 120)
    email = re.fullmatch(r"[^@\s]+@[^@\s]+\.[^@\s]+", value)
    phone = re.fullmatch(r"\+?[0-9 ()-]{7,24}", value) and len(re.sub(r"\D", "", value)) >= 7
    if not (email or phone):
        fail("請輸入有效電話或電子郵件")
    return value

"""業務規則：權限、狀態轉換與檢核。不含 SQL（見 database.py）與 HTTP（見 server.py）。"""
from io import BytesIO
import base64, hashlib, hmac, re, secrets
from PIL import Image, ImageFile
import database as db
from shared import *

MAX_PHOTO = 5 * 1024 * 1024
MAX_PIXELS = 20_000_000
SESSION_MILLIS = 7 * 86_400_000
MAX_LOGIN_FAILURES = 5
LOGIN_LOCK_MILLIS = 30_000
ImageFile.LOAD_TRUNCATED_IMAGES = False

# ── 身分與登入 ──
def derive(password, salt):
    return hashlib.pbkdf2_hmac("sha256", password.encode(), bytes.fromhex(salt), 310000).hex()

def username(value):
    return value.strip().lower()

def token_hash(token):
    return hashlib.sha256(token.encode()).hexdigest()

def device_hash(key):
    return token_hash(key) if re.fullmatch(r"[A-Za-z0-9_-]{43}", key) else None

def add_user(c, name, password, role="student"):
    if not re.fullmatch(r"[a-z0-9_.@-]{3,80}", name):
        fail("帳號須為 3 至 80 個英數字或常用符號")
    if not 8 <= len(password) <= 128:
        fail("密碼須為 8 至 128 字元")
    salt = secrets.token_hex(16)
    if db.insert_user(c, name, salt, derive(password, salt), role) is None:
        fail("帳號已存在", 409)

def session_user(c, token):
    return db.user_by_session(c, token_hash(token), now()) if token else None

def guest(c, key, create=True):
    """以裝置識別碼取得使用者；識別碼格式錯誤時回傳 None。"""
    hashed = device_hash(key)
    if not hashed:
        return None
    user = db.user_by_device(c, hashed)
    if user:
        return user
    if not create:
        return {"id": 0, "role": "student"}  # 尚無紀錄的裝置：查詢結果為空，不建立身分。
    db.begin(c)
    user = db.user_by_device(c, hashed)  # 取得寫入鎖後再確認一次，避免同時建立。
    if user:
        return user
    name = "裝置-" + secrets.token_hex(8)
    db.insert_device(c, hashed, db.insert_user(c, name, secrets.token_hex(16), secrets.token_hex(32), "student"))
    return db.user_by_name(c, name)

def require_admin(user):
    # 401：未登入或登入失效，App 會要求重新登入；403：已登入但不允許，保留登入。
    if not user:
        fail("管理者登入已失效，請重新登入", 401)
    if user["role"] != "admin":
        fail("須由管理者執行", 403)

def require_device(user):
    if not user:
        fail("無法確認本機紀錄識別資料，請重新開啟 App", 401)

def login(c, body, device_key):
    name = username(text(body, "username", True, 80))
    password = text(body, "password", True, 128)
    user = db.user_by_name(c, name)
    # 曾成功登入的裝置個別計次，他人輸錯密碼不會鎖住管理者原本的裝置；其餘裝置共用該帳號的次數。
    device = device_hash(device_key)
    counter = name + "|" + device if device and db.is_admin_device(c, name, device) else name
    attempts = db.login_attempts(c, counter)
    if attempts and attempts["until"] > now():
        fail("登入次數過多，請稍後重試", 429)
    if not user or user["role"] != "admin" or not hmac.compare_digest(user["digest"], derive(password, user["salt"])):
        failures = (attempts["failures"] if attempts else 0) + 1
        locked = failures >= MAX_LOGIN_FAILURES
        db.save_login_attempts(c, counter, 0 if locked else failures, now() + LOGIN_LOCK_MILLIS if locked else 0)
        c.commit()  # 錯誤次數須保留，不隨下方的錯誤復原。
        fail("帳號或密碼錯誤", 401)
    db.clear_login_attempts(c, counter)
    if device:
        db.remember_admin_device(c, name, device)
    db.delete_expired_sessions(c, now())
    token = secrets.token_urlsafe(32)
    db.insert_session(c, token_hash(token), user["id"], now() + SESSION_MILLIS)
    return {"token": token, "role": user["role"], "username": user["username"]}

def logout(c, token):
    db.delete_session(c, token_hash(token))
    return {"ok": True}

# ── 共用檢核與查詢 ──
def get_item(c, item_id):
    item = db.item(c, item_id)
    if item is None:
        fail("物品不存在", 404)
    return item

def can_claim(item):
    return item["type"] == FOUND and item["status"] in (WAIT, REVIEW)

def validate_photo(data):
    if len(data) > MAX_PHOTO or not data.startswith(b"\xff\xd8\xff") or not data.endswith(b"\xff\xd9"):
        fail("照片須為 5 MB 內的 JPEG")
    try:
        with Image.open(BytesIO(data)) as image:
            if image.format != "JPEG" or image.width * image.height > MAX_PIXELS:
                raise ValueError("invalid image")
            image.verify()
        with Image.open(BytesIO(data)) as image:
            image.load()
    except Exception:
        fail("照片無法完整讀取，請重新選擇照片")

def decode_photo(encoded):
    if not encoded:
        return None
    try:
        data = base64.b64decode(encoded, validate=True)
    except Exception:
        fail("照片格式錯誤")
    validate_photo(data)
    return data

def photo(c, item_id, user=None, private=False):
    if private:
        require_admin(user)
    item = get_item(c, item_id)
    if item["photo"] is None or (not private and item["status"] == WITHDRAWN):
        fail("照片不存在", 404)
    return item["photo"]

def item_view(item, private=False, admin_view=False):
    path = None
    if item["photo"] is not None:
        if item["status"] != WITHDRAWN:
            path = f"/photo/{item['id']}"
        elif admin_view:
            path = f"/admin/items/{item['id']}/photo"
    view = {key: item[key] for key in ITEM_PUBLIC_FIELDS}
    view["photoPath"] = path
    view.update({key: item[key] if private else None for key in ITEM_PRIVATE_FIELDS})
    return view

def claims_view(c, claims, own=False):
    result = []
    for claim in claims:
        view = dict(claim)
        view.pop("ownerId", None)
        item = get_item(c, claim["itemId"])
        view["waitingOther"] = claim["reviewState"] == REQUEST and item["status"] == READY
        view["itemName"] = item["name"]
        if claim["lostItemId"]:
            lost = get_item(c, claim["lostItemId"])
            view["lostItemName"] = lost["name"]
            view["lostItemPlace"] = lost["place"]
        if own and claim["reviewState"] == APPROVED:  # 核對通過後，申請人才看得到領取方式。
            view["pickup"] = item["custody"]
            view["pickupContact"] = item["contact"]
        result.append(view)
    return result

def record(c, user, before, action, reason=""):
    """在物品更新後寫入歷程。"""
    db.add_history(c, user["id"], now(), before, get_item(c, before["id"]), action, reason)

def cancel_linked_pending(c, user, lost_id, reason, exclude_item_id=None):
    """遺失公告結案時，結束其他仍關聯它的待審核申請；須在呼叫端的交易內執行。"""
    for found_id in db.found_items_pending_for(c, lost_id):
        if found_id == exclude_item_id:
            continue  # 正在交還的物品由 return_item 自行結案。
        before = get_item(c, found_id)
        db.set_linked_claims_state(c, lost_id, found_id, REQUEST, CANCELLED, reason)
        if before["status"] == REVIEW and not db.pending_count(c, found_id):
            db.set_item_status(c, found_id, WAIT)
        record(c, user, before, "關聯公告結案，認領申請結案", reason)

# ── 一般使用者 ──
def public_items(c):
    return [item_view(item) for item in db.public_items(c)]

def my_items(c, user):
    require_device(user)
    return [item_view(item, True) for item in db.items_of(c, user["id"])]

def my_claims(c, user):
    require_device(user)
    return claims_view(c, db.claims_by_owner(c, user["id"]), True)

def publish(c, user, body):
    require_device(user)
    kind = text(body, "type", True)
    name = text(body, "name", True, 100)
    place = text(body, "place", True, 200)
    category = text(body, "category", True, 40)
    happened = int(body["timeMillis"])
    if kind not in (LOST, FOUND) or happened <= 0 or happened > now() + 120000:
        fail("刊登類型或時間錯誤")
    source = int(body.get("sourceLostId") or 0)
    if source:
        lost = get_item(c, source)
        if kind != FOUND or lost["type"] != LOST or lost["status"] != WAIT:
            fail("遺失公告目前不可關聯", 409)
    custody = text(body, "custody", kind == FOUND, 300)
    owner_contact = contact(body)
    item_id = db.insert_item(c, ownerId=user["id"], type=kind, name=name, timeMillis=happened, place=place, category=category,
                             custody=custody, contact=owner_contact, photo=decode_photo(body.get("photo")), status=WAIT, sourceLostId=source or None)
    db.add_history(c, user["id"], now(), None, get_item(c, item_id), "建立物品")
    return {"id": item_id}

def submit_claim(c, user, body):
    require_device(user)
    item = get_item(c, int(body["itemId"]))
    claimant_contact = contact(body)
    reason = text(body, "reason", True, 1000)
    if not can_claim(item) or item["ownerId"] == user["id"]:
        fail("此物品目前不接受您的認領", 409)
    if db.has_pending_claim(c, item["id"], user["id"]):
        fail("已提出申請，請查看認領紀錄", 409)
    lost_id = int(body.get("lostItemId") or 0)
    if lost_id:
        lost = get_item(c, lost_id)
        if lost["ownerId"] != user["id"] or lost["type"] != LOST or lost["status"] != WAIT:
            fail("只能關聯自己尚未找回的遺失公告", 409)
    details = {key: text(body, key) for key in CLAIM_DETAIL_FIELDS}
    claim_id = db.insert_claim(c, itemId=item["id"], ownerId=user["id"], contact=claimant_contact, reason=reason, **details,
                               createdAt=now(), reviewState=REQUEST, lostItemId=lost_id or None)
    db.set_item_status(c, item["id"], REVIEW)
    record(c, user, item, "提出認領")
    return {"id": claim_id}

def manage_own_item(c, user, item_id, action, body):
    """action：edit 修改、close 自行找回、withdraw 撤回。"""
    require_device(user)
    item = get_item(c, item_id)
    if item["ownerId"] != user["id"]:
        fail("只能管理自己的公告", 403)
    if item["status"] != WAIT or db.pending_count(c, item_id):
        fail("目前不可修改或結案", 409)
    if db.lost_item_has_approval(c, item_id):
        fail("已有安排領取，請由管理者處理", 409)
    if action == "edit":
        if any(item[key] != body.get(old) for key, old in (("name", "oldName"), ("place", "oldPlace"), ("status", "oldStatus"))):
            fail("資料已變更，請重新載入", 409)
        db.set_item_info(c, item_id, text(body, "name", True, 100), text(body, "place", True, 200))
    else:
        if action == "close" and item["type"] != LOST:
            fail("拾獲物品須由管理者確認交還", 409)
        db.set_item_status(c, item_id, DONE if action == "close" else WITHDRAWN)
        if item["type"] == LOST:
            cancel_linked_pending(c, user, item_id, "失主已自行找回物品" if action == "close" else "發布者已撤回遺失公告")
    record(c, user, item, {"edit": "發布者修改", "close": "失主自行找回", "withdraw": "發布者撤回"}[action])
    return {"ok": True}

def cancel_claim(c, user, claim_id):
    require_device(user)
    claim = db.claim(c, claim_id)
    if not claim or claim["ownerId"] != user["id"]:
        fail("只能撤回自己的認領", 403)
    if claim["reviewState"] != REQUEST:
        fail("目前不可撤回", 409)
    item = get_item(c, claim["itemId"])
    db.set_claim_state(c, claim_id, CANCELLED, "申請者自行撤回")
    if item["status"] == REVIEW and not db.pending_count(c, item["id"]):
        db.set_item_status(c, item["id"], WAIT)
    record(c, user, item, "撤回認領")
    return {"ok": True}

# ── 管理者（呼叫前須先通過 require_admin）──
def admin_items(c):
    return [item_view(item, True, True) for item in db.all_items(c)]

def admin_claims(c):
    return claims_view(c, db.all_claims(c))

def admin_item_claims(c, item_id):
    get_item(c, item_id)
    return claims_view(c, db.claims_for_item(c, item_id))

def admin_item_history(c, item_id):
    get_item(c, item_id)
    return [dict(row) for row in db.history_for_item(c, item_id)]

def reject_admin_edit(c, item_id):
    get_item(c, item_id)
    fail("管理者不得修改發布者提供的物品名稱或地點", 403)

def withdraw_item(c, user, item_id, body):
    item = get_item(c, item_id)
    reason = text(body, "reason", True, 500)
    if item["status"] != body.get("expected") or item["status"] not in (WAIT, REVIEW, READY):
        fail("狀態已變更或公告已結案", 409)
    if item["type"] == LOST and db.lost_item_has_approval(c, item_id):
        fail("已有安排領取，請先從拾獲公告取消領取安排", 409)
    db.set_item_claims_state(c, item_id, (REQUEST, APPROVED), CANCELLED, "公告已由管理者下架")
    if item["type"] == LOST:
        cancel_linked_pending(c, user, item_id, "關聯的遺失公告已下架，仍可重新提出獨立申請")
    db.set_item_status(c, item_id, WITHDRAWN)
    record(c, user, item, "管理者下架", reason)
    return {"ok": True}

def return_item(c, user, item_id, body):
    item = get_item(c, item_id)
    reason = text(body, "reason", True, 500)
    if item["status"] != body.get("expected") or item["status"] not in (WAIT, READY):
        fail("狀態已變更或尚未完成審核", 409)
    if item["type"] == LOST and db.lost_item_has_approval(c, item_id):
        fail("請從關聯的拾獲物品確認交還", 409)
    approved = db.approved_claim(c, item_id)
    if approved and approved["lostItemId"]:
        lost = get_item(c, approved["lostItemId"])
        if lost["status"] != WAIT:
            fail("關聯公告狀態已變更，請重新核對", 409)
        db.close_lost_item(c, lost["id"], item_id)
        record(c, user, lost, "關聯物品交還", reason)
        cancel_linked_pending(c, user, lost["id"], "關聯遺失公告已完成交還", exclude_item_id=item_id)
    if item["status"] == WAIT and db.pending_count(c, item_id):
        fail("請先完成審核", 409)
    if item["type"] == FOUND and not approved:
        # 沒有已核准的申請，歷程須留下領取人與核對說明。
        reason = "領取人：" + text(body, "recipient", True, 100) + "；核對說明：" + reason
    if item["type"] == LOST:
        cancel_linked_pending(c, user, item_id, "關聯遺失公告已由管理者確認找回")
    db.set_item_claims_state(c, item_id, (APPROVED,), CLOSED, reason)
    db.set_item_claims_state(c, item_id, (REQUEST,), CANCELLED, reason)
    db.set_item_status(c, item_id, DONE)
    record(c, user, item, "確認交還", reason)
    return {"ok": True}

def reopen_item(c, user, item_id, body):
    item = get_item(c, item_id)
    reason = text(body, "reason", True, 500)
    if item["status"] != body.get("expected") or item["status"] not in (READY, DONE):
        fail("狀態已變更或目前不可重新開放", 409)
    if item["closedByFoundId"]:
        fail("請從關聯的拾獲物品重新開放", 409)
    for lost in db.lost_items_closed_by(c, item_id):
        db.restore_lost_item(c, lost["id"])
        record(c, user, lost, "關聯物品重新開放", reason)
    db.set_item_claims_state(c, item_id, (APPROVED, CLOSED), CANCELLED, reason)
    db.set_item_status(c, item_id, REVIEW if db.pending_count(c, item_id) else WAIT)
    record(c, user, item, "重新開放", reason)
    return {"ok": True}

def decide_claim(c, user, claim_id, body):
    claim = db.claim(c, claim_id)
    if not claim or claim["reviewState"] != REQUEST:
        fail("申請已處理", 409)
    item = get_item(c, claim["itemId"])
    if not can_claim(item):
        fail("物品已安排領取", 409)
    approve = body.get("approve")
    if not isinstance(approve, bool):
        fail("決策格式錯誤")
    reason = text(body, "reason", not approve, 500)
    if approve and claim["lostItemId"]:
        lost = get_item(c, claim["lostItemId"])
        if lost["status"] != WAIT or lost["ownerId"] != claim["ownerId"]:
            fail("關聯遺失公告已變更，請退回申請後重新提出", 409)
        if db.lost_item_has_approval(c, lost["id"]):
            fail("該遺失公告已安排其他物品領取", 409)
    db.set_claim_state(c, claim_id, APPROVED if approve else REJECTED, reason)
    db.set_item_status(c, item["id"], READY if approve else REVIEW if db.pending_count(c, item["id"]) else WAIT)
    record(c, user, item, "核對通過" if approve else "退回認領", reason)
    return {"ok": True}

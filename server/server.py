"""Shared CampusLostFound API. Run behind HTTPS for deployment."""
from io import BytesIO
from PIL import Image, ImageFile
import argparse, base64, getpass, hashlib, hmac, json, os, re, secrets, sqlite3, time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from urllib.parse import urlsplit
DB = Path(os.environ.get("CAMPUS_DB", str(Path(__file__).parent / "campus.db")))
WAIT, REVIEW, READY, DONE = "待認領","審核中","待領取","已領回"
REQUEST, APPROVED, REJECTED, CLOSED, CANCELLED = "待審核","核對通過","未通過","已領取","已結案"
WITHDRAWN="已撤回"
MAX_PHOTO=5*1024*1024
MAX_PIXELS=20_000_000
ImageFile.LOAD_TRUNCATED_IMAGES=False
def validate_photo(data):
    if len(data)>MAX_PHOTO or not data.startswith(b"\xff\xd8\xff") or not data.endswith(b"\xff\xd9"):
        fail("照片須為 5 MB 內的 JPEG")
    try:
        with Image.open(BytesIO(data)) as image:
            if image.format!="JPEG" or image.width*image.height>MAX_PIXELS:
                raise ValueError("invalid image")
            image.verify()
        with Image.open(BytesIO(data)) as image:
            image.load()
    except Exception:
        fail("照片無法完整讀取，請重新選擇照片")
def now(): return int(time.time()*1000)
def connect():
    c=sqlite3.connect(DB,timeout=10); c.row_factory=sqlite3.Row
    c.execute("PRAGMA foreign_keys=ON"); return c
def init():
    with connect() as c:
        c.executescript("""
        CREATE TABLE IF NOT EXISTS users(id INTEGER PRIMARY KEY, username TEXT UNIQUE NOT NULL, salt TEXT NOT NULL, digest TEXT NOT NULL, role TEXT NOT NULL CHECK(role IN ('student','admin')));
        CREATE TABLE IF NOT EXISTS sessions(token TEXT PRIMARY KEY, userId INTEGER REFERENCES users(id), expires INTEGER NOT NULL);
        CREATE TABLE IF NOT EXISTS items(id INTEGER PRIMARY KEY, ownerId INTEGER NOT NULL REFERENCES users(id), type TEXT NOT NULL, name TEXT NOT NULL, timeMillis INTEGER NOT NULL, place TEXT NOT NULL, category TEXT NOT NULL, custody TEXT, contact TEXT, photo BLOB, status TEXT NOT NULL);
        CREATE TABLE IF NOT EXISTS claims(id INTEGER PRIMARY KEY, itemId INTEGER NOT NULL REFERENCES items(id), ownerId INTEGER NOT NULL REFERENCES users(id), contact TEXT NOT NULL, reason TEXT NOT NULL, appearance TEXT, color TEXT, brand TEXT,specialMark TEXT,lostTime TEXT,lostPlace TEXT,createdAt INTEGER NOT NULL,reviewState TEXT NOT NULL,decisionReason TEXT);
        CREATE TABLE IF NOT EXISTS history(id INTEGER PRIMARY KEY, itemId INTEGER NOT NULL REFERENCES items(id), actorId INTEGER NOT NULL REFERENCES users(id), changedAt INTEGER NOT NULL, action TEXT NOT NULL, reason TEXT, oldName TEXT,newName TEXT,oldPlace TEXT,newPlace TEXT,oldStatus TEXT,newStatus TEXT);
        CREATE TABLE IF NOT EXISTS login_attempts(username TEXT PRIMARY KEY, failures INTEGER NOT NULL, until INTEGER NOT NULL);
        CREATE TABLE IF NOT EXISTS admin_devices(username TEXT NOT NULL, keyHash TEXT NOT NULL, PRIMARY KEY(username,keyHash));
        CREATE TABLE IF NOT EXISTS guest_keys(keyHash TEXT PRIMARY KEY, userId INTEGER UNIQUE NOT NULL REFERENCES users(id));
        CREATE INDEX IF NOT EXISTS items_owner ON items(ownerId);
        CREATE INDEX IF NOT EXISTS claims_item ON claims(itemId);
        CREATE INDEX IF NOT EXISTS claims_owner ON claims(ownerId);
        """)
        for table,column in (("items","sourceLostId"),("items","closedByFoundId"),("claims","lostItemId")):
            if column not in {row["name"] for row in c.execute("PRAGMA table_info("+table+")")}:
                c.execute("ALTER TABLE "+table+" ADD COLUMN "+column+" INTEGER REFERENCES items(id)")
def derive(password,salt): return hashlib.pbkdf2_hmac("sha256",password.encode(),bytes.fromhex(salt),310000).hex()
def username(s): return s.strip().lower()
def add_user(c,u,p,role="student"):
    if not re.fullmatch(r"[a-z0-9_.@-]{3,80}",u): raise ApiError(400,"帳號須為 3 至 80 個英數字或常用符號")
    if not 8<=len(p)<=128: raise ApiError(400,"密碼須為 8 至 128 字元")
    salt=secrets.token_hex(16)
    try: c.execute("INSERT INTO users(username,salt,digest,role) VALUES(?,?,?,?)",(u,salt,derive(p,salt),role))
    except sqlite3.IntegrityError: raise ApiError(409,"帳號已存在")
class ApiError(Exception):
    def __init__(self,status,message): self.status=status;self.message=message
def fail(msg,status=400): raise ApiError(status,msg)
def val(b,k,required=False,limit=500):
    s=b.get(k,"")
    if s is None: s=""
    if not isinstance(s,str): fail("欄位格式錯誤")
    s=s.strip()
    if (required and not s) or len(s)>limit: fail("欄位缺漏或過長："+k)
    return s
def contact(b):
    s=val(b,"contact",True,120)
    if not (re.fullmatch(r"[^@\s]+@[^@\s]+\.[^@\s]+",s) or (re.fullmatch(r"\+?[0-9 ()-]{7,24}",s) and len(re.sub(r"\D","",s))>=7)): fail("請輸入有效電話或電子郵件")
    return s
def get_item(c,i):
    x=c.execute("SELECT * FROM items WHERE id=?",(i,)).fetchone()
    if x is None: fail("物品不存在",404)
    return x
def can_claim(i): return i["type"]=="拾獲" and i["status"] in (WAIT,REVIEW)
def admin(u):
    # 401：未登入或登入失效，App 會要求重新登入；403：已登入但不允許，保留登入。
    if not u: fail("管理者登入已失效，請重新登入",401)
    if u["role"]!="admin": fail("須由管理者執行",403)
def logged(u):
    if not u: fail("無法確認本機紀錄識別資料，請重新開啟 App",401)
def device_hash(key): return hashlib.sha256(key.encode()).hexdigest() if re.fullmatch(r"[A-Za-z0-9_-]{43}",key) else None
def guest(c,key,create=True):
    hashed=device_hash(key)
    if not hashed: return None
    row=c.execute("SELECT users.* FROM users JOIN guest_keys ON users.id=guest_keys.userId WHERE keyHash=?",(hashed,)).fetchone()
    if row: return row
    if not create: return {"id":0,"role":"student"} # 尚無紀錄的裝置：查詢結果為空，不建立身分。
    if not c.in_transaction: c.execute("BEGIN IMMEDIATE")
    row=c.execute("SELECT users.* FROM users JOIN guest_keys ON users.id=guest_keys.userId WHERE keyHash=?",(hashed,)).fetchone()
    if row: return row
    uid=c.execute("INSERT INTO users(username,salt,digest,role) VALUES(?,?,?,?)",("裝置-"+secrets.token_hex(8),secrets.token_hex(16),secrets.token_hex(32),"student")).lastrowid
    c.execute("INSERT INTO guest_keys VALUES(?,?)",(hashed,uid))
    return c.execute("SELECT * FROM users WHERE id=?",(uid,)).fetchone()
def history(c,u,old,new,action,reason=""):
    c.execute("INSERT INTO history(itemId,actorId,changedAt,action,reason,oldName,newName,oldPlace,newPlace,oldStatus,newStatus) VALUES(?,?,?,?,?,?,?,?,?,?,?)",(new["id"],u["id"],now(),action,reason,old["name"] if old else None,new["name"],old["place"] if old else None,new["place"],old["status"] if old else None,new["status"]))
def item_json(x,priv=False,admin_view=False):
    photo = None
    if x["photo"] is not None:
        if x["status"]!=WITHDRAWN: photo="/photo/"+str(x["id"])
        elif admin_view: photo="/admin/items/"+str(x["id"])+"/photo"
    return {k:x[k] for k in ("id","type","name","timeMillis","place","category","status","sourceLostId","closedByFoundId")} | {"photoPath":photo,"custody":x["custody"] if priv else None,"contact":x["contact"] if priv else None}
def claims_json(c,rows,own=False):
    result=[]
    for r in rows:
        x=dict(r); x.pop("ownerId",None)
        i=get_item(c,r["itemId"])
        x["waitingOther"]=r["reviewState"]==REQUEST and i["status"]==READY
        x["itemName"]=i["name"]
        if r["lostItemId"]:
            lost=get_item(c,r["lostItemId"]);x["lostItemName"]=lost["name"];x["lostItemPlace"]=lost["place"]
        if own and r["reviewState"]==APPROVED:
            i=get_item(c,r["itemId"]);x["pickup"]=i["custody"];x["pickupContact"]=i["contact"]
        result.append(x)
    return result
class Handler(BaseHTTPRequestHandler):
    def log_message(self,*_): pass # Do not log personal data.
    def send_json(self,s,obj):
        b=json.dumps(obj,ensure_ascii=False).encode();self.send_response(s);self.send_header("Content-Type","application/json; charset=utf-8");self.send_header("Content-Length",str(len(b)));self.send_header("Cache-Control","no-store");self.end_headers();self.wfile.write(b)
    def do_GET(self): self.handle_api()
    def do_POST(self): self.handle_api()
    def handle_api(self):
        c=connect()
        try:
            p=urlsplit(self.path).path; method=self.command
            b={}
            if method=="POST":
                try: n=int(self.headers.get("Content-Length","0"))
                except ValueError: fail("格式錯誤")
                if n<0 or n>8*1024*1024: fail("檔案太大",413)
                try: b=json.loads(self.rfile.read(n))
                except Exception: fail("無效 JSON")
                if not isinstance(b,dict): fail("無效 JSON")
                c.execute("BEGIN IMMEDIATE")
            raw=self.headers.get("Authorization","")
            token=raw[7:] if raw.startswith("Bearer ") else ""
            hashed=hashlib.sha256(token.encode()).hexdigest()
            u=c.execute("SELECT users.* FROM users JOIN sessions ON users.id=sessions.userId WHERE token=? AND expires>?",(hashed,now())).fetchone() if token else None
            public_photo=re.fullmatch(r"/photo/(\d+)",p)
            private_photo=re.fullmatch(r"/admin/items/(\d+)/photo",p)
            if method=="GET" and (public_photo or private_photo):
                if private_photo: admin(u)
                i=get_item(c,int((public_photo or private_photo)[1])); data=i["photo"]
                if data is None or (public_photo and i["status"]==WITHDRAWN): fail("照片不存在",404)
                self.send_response(200);self.send_header("Content-Type","image/jpeg");self.send_header("Content-Length",str(len(data)));self.send_header("Cache-Control","no-store");self.send_header("X-Content-Type-Options","nosniff");self.end_headers();self.wfile.write(data);return
            if not p.startswith("/admin/") and p not in ("/login","/logout"):
                create=method=="POST" and p in ("/items","/claims")
                if create or p.startswith("/my/"):
                    u=guest(c,self.headers.get("X-Guest-Key",""),create)
                else: u=None
            result=self.route(c,u,b,p,method,hashed);c.commit();self.send_json(200,result)
        except ApiError as e:
            c.rollback();self.send_json(e.status,{"error":e.message})
        except (ValueError,TypeError,KeyError):
            c.rollback();self.send_json(400,{"error":"資料格式錯誤"})
        except Exception:
            c.rollback();self.send_json(500,{"error":"伺服器暫時無法處理"})
        finally: c.close()
    def route(self,c,u,b,p,m,hashed):
        if p=="/health" and m=="GET": return {"ok":True}
        if p=="/login" and m=="POST":
            name=username(val(b,"username",True,80)); pw=val(b,"password",True,128)
            row=c.execute("SELECT * FROM users WHERE username=?",(name,)).fetchone()
            # 曾成功登入的裝置個別計次，他人輸錯密碼不會鎖住管理者原本的裝置；其餘裝置共用該帳號的次數。
            device=device_hash(self.headers.get("X-Guest-Key",""))
            known=device and c.execute("SELECT 1 FROM admin_devices WHERE username=? AND keyHash=?",(name,device)).fetchone()
            counter=name+"|"+device if known else name
            attempts=c.execute("SELECT * FROM login_attempts WHERE username=?",(counter,)).fetchone()
            if attempts and attempts["until"]>now(): fail("登入次數過多，請稍後重試",429)
            if not row or row["role"]!="admin" or not hmac.compare_digest(row["digest"],derive(pw,row["salt"])):
                fails=(attempts["failures"] if attempts else 0)+1
                c.execute("INSERT OR REPLACE INTO login_attempts VALUES(?,?,?)",(counter,0 if fails>=5 else fails,now()+30000 if fails>=5 else 0));c.commit()
                fail("帳號或密碼錯誤",401)
            c.execute("DELETE FROM login_attempts WHERE username=?",(counter,))
            if device: c.execute("INSERT OR IGNORE INTO admin_devices VALUES(?,?)",(name,device))
            c.execute("DELETE FROM sessions WHERE expires<=?",(now(),))
            t=secrets.token_urlsafe(32)
            c.execute("INSERT INTO sessions VALUES(?,?,?)",(hashlib.sha256(t.encode()).hexdigest(),row["id"],now()+7*86400000))
            return {"token":t,"role":row["role"],"username":row["username"]}
        if p=="/logout" and m=="POST":
            c.execute("DELETE FROM sessions WHERE token=?",(hashed,));return {"ok":True}
        if p=="/items" and m=="GET":
            return [item_json(x) for x in c.execute("SELECT * FROM items WHERE status<>? ORDER BY timeMillis DESC",(WITHDRAWN,))]
        if p=="/my/items" and m=="GET":
            logged(u);return [item_json(x,True) for x in c.execute("SELECT * FROM items WHERE ownerId=? ORDER BY timeMillis DESC",(u["id"],))]
        if p=="/my/claims" and m=="GET":
            logged(u);return claims_json(c,c.execute("SELECT * FROM claims WHERE ownerId=? ORDER BY createdAt DESC",(u["id"],)),True)
        if p=="/items" and m=="POST":
            logged(u); typ=val(b,"type",True);name=val(b,"name",True,100);place=val(b,"place",True,200);cat=val(b,"category",True,40);ts=int(b["timeMillis"])
            if typ not in ("遺失","拾獲") or ts<=0 or ts>now()+120000: fail("刊登類型或時間錯誤")
            source=int(b.get("sourceLostId") or 0)
            if source:
                lost=get_item(c,source)
                if typ!="拾獲" or lost["type"]!="遺失" or lost["status"]!=WAIT: fail("遺失公告目前不可關聯",409)
            custody=val(b,"custody",typ=="拾獲",300);ct=contact(b)
            photo=b.get("photo")
            if photo:
                try: photo=base64.b64decode(photo,validate=True)
                except Exception: fail("照片格式錯誤")
                validate_photo(photo)
            else: photo=None
            i=c.execute("INSERT INTO items(ownerId,type,name,timeMillis,place,category,custody,contact,photo,status,sourceLostId) VALUES(?,?,?,?,?,?,?,?,?,?,?)",(u["id"],typ,name,ts,place,cat,custody,ct,photo,WAIT,source or None)).lastrowid
            history(c,u,None,get_item(c,i),"建立物品");return {"id":i}
        if p=="/claims" and m=="POST":
            logged(u);i=get_item(c,int(b["itemId"]));ct=contact(b);reason=val(b,"reason",True,1000)
            if not can_claim(i) or i["ownerId"]==u["id"]: fail("此物品目前不接受您的認領",409)
            if c.execute("SELECT 1 FROM claims WHERE itemId=? AND ownerId=? AND reviewState=?",(i["id"],u["id"],REQUEST)).fetchone(): fail("已提出申請，請查看認領紀錄",409)
            lostid=int(b.get("lostItemId") or 0)
            if lostid:
                lost=get_item(c,lostid)
                if lost["ownerId"]!=u["id"] or lost["type"]!="遺失" or lost["status"]!=WAIT: fail("只能關聯自己尚未找回的遺失公告",409)
            keys=("appearance","color","brand","specialMark","lostTime","lostPlace")
            n=c.execute("INSERT INTO claims(itemId,ownerId,contact,reason,appearance,color,brand,specialMark,lostTime,lostPlace,createdAt,reviewState,lostItemId) VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?)",(i["id"],u["id"],ct,reason,*[val(b,k) for k in keys],now(),REQUEST,lostid or None)).lastrowid
            c.execute("UPDATE items SET status=? WHERE id=?",(REVIEW,i["id"]));history(c,u,i,get_item(c,i["id"]),"提出認領");return {"id":n}
        match=re.fullmatch(r"/my/items/(\d+)/(edit|close|withdraw)",p)
        if match and m=="POST":
            logged(u);iid=int(match[1]);act=match[2];i=get_item(c,iid)
            if i["ownerId"]!=u["id"]: fail("只能管理自己的公告",403)
            if i["status"]!=WAIT or pending(c,iid): fail("目前不可修改或結案",409)
            if c.execute("SELECT 1 FROM claims WHERE lostItemId=? AND reviewState=?",(iid,APPROVED)).fetchone(): fail("已有安排領取，請由管理者處理",409)
            if act=="edit":
                if any(i[k]!=b.get("old"+k[0].upper()+k[1:]) for k in ("name","place","status")): fail("資料已變更，請重新載入",409)
                c.execute("UPDATE items SET name=?,place=? WHERE id=?",(val(b,"name",True,100),val(b,"place",True,200),iid))
            else:
                if act=="close" and i["type"]!="遺失": fail("拾獲物品須由管理者確認交還",409)
                c.execute("UPDATE items SET status=? WHERE id=?",(DONE if act=="close" else WITHDRAWN,iid))
            if i["type"]=="遺失" and act in ("close","withdraw"):
                reason="失主已自行找回物品" if act=="close" else "發布者已撤回遺失公告"
                cancel_linked_pending(c,u,iid,reason)
            history(c,u,i,get_item(c,iid),{"edit":"發布者修改","close":"失主自行找回","withdraw":"發布者撤回"}[act]);return {"ok":True}
        match=re.fullmatch(r"/my/claims/(\d+)/cancel",p)
        if match and m=="POST":
            logged(u);r=c.execute("SELECT * FROM claims WHERE id=?",(int(match[1]),)).fetchone()
            if not r or r["ownerId"]!=u["id"]: fail("只能撤回自己的認領",403)
            if r["reviewState"]!=REQUEST: fail("目前不可撤回",409)
            i=get_item(c,r["itemId"]);c.execute("UPDATE claims SET reviewState=?,decisionReason=? WHERE id=?",(CANCELLED,"申請者自行撤回",r["id"]))
            if i["status"]==REVIEW and not pending(c,i["id"]): c.execute("UPDATE items SET status=? WHERE id=?",(WAIT,i["id"]))
            history(c,u,i,get_item(c,i["id"]),"撤回認領");return {"ok":True}
        if p.startswith("/admin/"):
            admin(u)
            if p=="/admin/items" and m=="GET": return [item_json(x,True,True) for x in c.execute("SELECT * FROM items ORDER BY timeMillis DESC")]
            if p=="/admin/claims" and m=="GET": return claims_json(c,c.execute("SELECT * FROM claims ORDER BY createdAt DESC"))
            match=re.fullmatch(r"/admin/items/(\d+)/(claims|history|edit|return|reopen|withdraw)",p)
            if match:
                iid=int(match[1]);act=match[2];i=get_item(c,iid)
                if m=="GET" and act=="claims": return claims_json(c,c.execute("SELECT * FROM claims WHERE itemId=? ORDER BY createdAt DESC",(iid,)))
                if m=="GET" and act=="history": return [dict(x) for x in c.execute("SELECT history.*, users.username AS actor FROM history JOIN users ON users.id=history.actorId WHERE itemId=? ORDER BY history.id DESC",(iid,))]
                if m=="POST":
                    if act=="edit":
                        fail("管理者不得修改發布者提供的物品名稱或地點",403)
                    reason=val(b,"reason",True,500)
                    if act=="withdraw":
                        if i["status"]!=b.get("expected") or i["status"] not in (WAIT,REVIEW,READY):
                            fail("狀態已變更或公告已結案",409)
                        if i["type"]=="遺失" and c.execute("SELECT 1 FROM claims WHERE lostItemId=? AND reviewState=?",(iid,APPROVED)).fetchone():
                            fail("已有安排領取，請先從拾獲公告取消領取安排",409)
                        c.execute("UPDATE claims SET reviewState=?,decisionReason=? WHERE itemId=? AND reviewState IN (?,?)",(CANCELLED,"公告已由管理者下架",iid,REQUEST,APPROVED))
                        if i["type"]=="遺失":
                            cancel_linked_pending(c,u,iid,"關聯的遺失公告已下架，仍可重新提出獨立申請")
                        c.execute("UPDATE items SET status=? WHERE id=?",(WITHDRAWN,iid))
                        history(c,u,i,get_item(c,iid),"管理者下架",reason);return {"ok":True}
                    if act=="return":
                        if i["status"]!=b.get("expected") or i["status"] not in (WAIT,READY): fail("狀態已變更或尚未完成審核",409)
                        if i["type"]=="遺失" and c.execute("SELECT 1 FROM claims WHERE lostItemId=? AND reviewState=?",(iid,APPROVED)).fetchone(): fail("請從關聯的拾獲物品確認交還",409)
                        approved=c.execute("SELECT lostItemId FROM claims WHERE itemId=? AND reviewState=?",(iid,APPROVED)).fetchone()
                        if approved and approved["lostItemId"]:
                            lost=get_item(c,approved["lostItemId"])
                            if lost["status"]!=WAIT: fail("關聯公告狀態已變更，請重新核對",409)
                            c.execute("UPDATE items SET status=?,closedByFoundId=? WHERE id=?",(DONE,iid,lost["id"]))
                            history(c,u,lost,get_item(c,lost["id"]),"關聯物品交還",reason)
                            cancel_linked_pending(c,u,lost["id"],"關聯遺失公告已完成交還",exclude_item_id=iid)
                        if i["status"]==WAIT and pending(c,iid): fail("請先完成審核",409)
                        if i["type"]=="拾獲" and not approved:
                            # 沒有已核准的申請，歷程須留下領取人與核對說明。
                            reason="領取人："+val(b,"recipient",True,100)+"；核對說明："+reason
                        if i["type"]=="遺失":
                            cancel_linked_pending(c,u,iid,"關聯遺失公告已由管理者確認找回")
                        c.execute("UPDATE claims SET reviewState=?,decisionReason=? WHERE itemId=? AND reviewState=?",(CLOSED,reason,iid,APPROVED))
                        c.execute("UPDATE claims SET reviewState=?,decisionReason=? WHERE itemId=? AND reviewState=?",(CANCELLED,reason,iid,REQUEST))
                        state=DONE
                    elif act=="reopen":
                        if i["status"]!=b.get("expected") or i["status"] not in (READY,DONE): fail("狀態已變更或目前不可重新開放",409)
                        if i["closedByFoundId"]: fail("請從關聯的拾獲物品重新開放",409)
                        for lost in c.execute("SELECT * FROM items WHERE closedByFoundId=? AND status=?",(iid,DONE)).fetchall():
                            c.execute("UPDATE items SET status=?,closedByFoundId=NULL WHERE id=?",(WAIT,lost["id"]))
                            history(c,u,lost,get_item(c,lost["id"]),"關聯物品重新開放",reason)
                        c.execute("UPDATE claims SET reviewState=?,decisionReason=? WHERE itemId=? AND reviewState IN (?,?)",(CANCELLED,reason,iid,APPROVED,CLOSED));state=REVIEW if pending(c,iid) else WAIT
                    else: fail("操作不存在",404)
                    c.execute("UPDATE items SET status=? WHERE id=?",(state,iid));history(c,u,i,get_item(c,iid),"確認交還" if act=="return" else "重新開放",reason);return {"ok":True}
            match=re.fullmatch(r"/admin/claims/(\d+)/decide",p)
            if match and m=="POST":
                r=c.execute("SELECT * FROM claims WHERE id=?",(int(match[1]),)).fetchone()
                if not r or r["reviewState"]!=REQUEST: fail("申請已處理",409)
                i=get_item(c,r["itemId"])
                if not can_claim(i): fail("物品已安排領取",409)
                approve=b.get("approve")
                if not isinstance(approve,bool): fail("決策格式錯誤")
                reason=val(b,"reason",not approve,500)
                if approve and r["lostItemId"]:
                    lost=get_item(c,r["lostItemId"])
                    if lost["status"]!=WAIT or lost["ownerId"]!=r["ownerId"]: fail("關聯遺失公告已變更，請退回申請後重新提出",409)
                    if c.execute("SELECT 1 FROM claims WHERE lostItemId=? AND reviewState=?",(lost["id"],APPROVED)).fetchone(): fail("該遺失公告已安排其他物品領取",409)
                c.execute("UPDATE claims SET reviewState=?,decisionReason=? WHERE id=?",(APPROVED if approve else REJECTED,reason,r["id"]))
                state=READY if approve else REVIEW if pending(c,i["id"]) else WAIT
                c.execute("UPDATE items SET status=? WHERE id=?",(state,i["id"]));history(c,u,i,get_item(c,i["id"]),"核對通過" if approve else "退回認領",reason);return {"ok":True}
        fail("找不到功能",404)
def pending(c,i): return c.execute("SELECT count(*) FROM claims WHERE itemId=? AND reviewState=?",(i,REQUEST)).fetchone()[0]
def cancel_linked_pending(c,u,lost_id,reason,exclude_item_id=None):
    """Cancel obsolete linked requests inside the caller's existing transaction."""
    rows=c.execute("SELECT DISTINCT itemId FROM claims WHERE lostItemId=? AND reviewState=?",(lost_id,REQUEST)).fetchall()
    for row in rows:
        found_id=row["itemId"]
        if found_id==exclude_item_id:
            continue  # Current return handler closes its own remaining requests.
        before=get_item(c,found_id)
        c.execute("UPDATE claims SET reviewState=?,decisionReason=? WHERE lostItemId=? AND itemId=? AND reviewState=?",(CANCELLED,reason,lost_id,found_id,REQUEST))
        if before["status"]==REVIEW and not pending(c,found_id):
            c.execute("UPDATE items SET status=? WHERE id=?",(WAIT,found_id))
        history(c,u,before,get_item(c,found_id),"關聯公告結案，認領申請結案",reason)
if __name__=="__main__":
    parser=argparse.ArgumentParser();parser.add_argument("--host",default="127.0.0.1");parser.add_argument("--port",type=int,default=8765);parser.add_argument("--create-admin");args=parser.parse_args()
    init()
    if args.create_admin:
        p=getpass.getpass("管理者密碼（至少 8 字元）：")
        if p!=getpass.getpass("再次輸入："): raise SystemExit("密碼不一致")
        with connect() as c: add_user(c,username(args.create_admin),p,"admin")
        print("管理者建立成功")
    else:
        print(f"CampusLostFound API: http://{args.host}:{args.port}",flush=True)
        ThreadingHTTPServer((args.host,args.port),Handler).serve_forever()

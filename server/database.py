"""資料存取：所有 SQL 都在這裡，不判斷業務規則。交易由呼叫端開始與提交。"""
import os, sqlite3
from pathlib import Path
from shared import APPROVED, DONE, REQUEST, WAIT, WITHDRAWN

DB = Path(os.environ.get("CAMPUS_DB", str(Path(__file__).parent / "campus.db")))

def connect():
    c = sqlite3.connect(DB, timeout=10)
    c.row_factory = sqlite3.Row
    c.execute("PRAGMA foreign_keys=ON")
    return c

def begin(c):
    if not c.in_transaction:
        c.execute("BEGIN IMMEDIATE")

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
        for table, column in (("items", "sourceLostId"), ("items", "closedByFoundId"), ("claims", "lostItemId")):
            if column not in {row["name"] for row in c.execute(f"PRAGMA table_info({table})")}:
                c.execute(f"ALTER TABLE {table} ADD COLUMN {column} INTEGER REFERENCES items(id)")

def _insert(c, table, values):
    """欄位名稱只來自程式內的固定字串，值一律以參數傳入。"""
    columns = ",".join(values)
    marks = ",".join("?" * len(values))
    return c.execute(f"INSERT INTO {table}({columns}) VALUES({marks})", tuple(values.values())).lastrowid

# ── 使用者、裝置與登入 ──
def user_by_name(c, name):
    return c.execute("SELECT * FROM users WHERE username=?", (name,)).fetchone()

def user_by_session(c, token_hash, at):
    return c.execute("SELECT users.* FROM users JOIN sessions ON users.id=sessions.userId WHERE token=? AND expires>?", (token_hash, at)).fetchone()

def user_by_device(c, key_hash):
    return c.execute("SELECT users.* FROM users JOIN guest_keys ON users.id=guest_keys.userId WHERE keyHash=?", (key_hash,)).fetchone()

def insert_user(c, name, salt, digest, role):
    """帳號重複時回傳 None。"""
    try:
        return _insert(c, "users", {"username": name, "salt": salt, "digest": digest, "role": role})
    except sqlite3.IntegrityError:
        return None

def insert_device(c, key_hash, user_id):
    c.execute("INSERT INTO guest_keys VALUES(?,?)", (key_hash, user_id))

def insert_session(c, token_hash, user_id, expires):
    c.execute("INSERT INTO sessions VALUES(?,?,?)", (token_hash, user_id, expires))

def delete_session(c, token_hash):
    c.execute("DELETE FROM sessions WHERE token=?", (token_hash,))

def delete_expired_sessions(c, at):
    c.execute("DELETE FROM sessions WHERE expires<=?", (at,))

def is_admin_device(c, name, key_hash):
    return c.execute("SELECT 1 FROM admin_devices WHERE username=? AND keyHash=?", (name, key_hash)).fetchone() is not None

def remember_admin_device(c, name, key_hash):
    c.execute("INSERT OR IGNORE INTO admin_devices VALUES(?,?)", (name, key_hash))

def login_attempts(c, counter):
    return c.execute("SELECT * FROM login_attempts WHERE username=?", (counter,)).fetchone()

def save_login_attempts(c, counter, failures, until):
    c.execute("INSERT OR REPLACE INTO login_attempts VALUES(?,?,?)", (counter, failures, until))

def clear_login_attempts(c, counter):
    c.execute("DELETE FROM login_attempts WHERE username=?", (counter,))

# ── 物品 ──
def item(c, item_id):
    return c.execute("SELECT * FROM items WHERE id=?", (item_id,)).fetchone()

def public_items(c):
    return c.execute("SELECT * FROM items WHERE status<>? ORDER BY timeMillis DESC", (WITHDRAWN,)).fetchall()

def items_of(c, owner_id):
    return c.execute("SELECT * FROM items WHERE ownerId=? ORDER BY timeMillis DESC", (owner_id,)).fetchall()

def all_items(c):
    return c.execute("SELECT * FROM items ORDER BY timeMillis DESC").fetchall()

def insert_item(c, **values):
    return _insert(c, "items", values)

def set_item_status(c, item_id, status):
    c.execute("UPDATE items SET status=? WHERE id=?", (status, item_id))

def set_item_info(c, item_id, name, place):
    c.execute("UPDATE items SET name=?,place=? WHERE id=?", (name, place, item_id))

def close_lost_item(c, lost_id, found_id):
    c.execute("UPDATE items SET status=?,closedByFoundId=? WHERE id=?", (DONE, found_id, lost_id))

def lost_items_closed_by(c, found_id):
    return c.execute("SELECT * FROM items WHERE closedByFoundId=? AND status=?", (found_id, DONE)).fetchall()

def restore_lost_item(c, lost_id):
    c.execute("UPDATE items SET status=?,closedByFoundId=NULL WHERE id=?", (WAIT, lost_id))

# ── 認領申請 ──
def claim(c, claim_id):
    return c.execute("SELECT * FROM claims WHERE id=?", (claim_id,)).fetchone()

def claims_by_owner(c, owner_id):
    return c.execute("SELECT * FROM claims WHERE ownerId=? ORDER BY createdAt DESC", (owner_id,)).fetchall()

def claims_for_item(c, item_id):
    return c.execute("SELECT * FROM claims WHERE itemId=? ORDER BY createdAt DESC", (item_id,)).fetchall()

def all_claims(c):
    return c.execute("SELECT * FROM claims ORDER BY createdAt DESC").fetchall()

def insert_claim(c, **values):
    return _insert(c, "claims", values)

def set_claim_state(c, claim_id, state, reason):
    c.execute("UPDATE claims SET reviewState=?,decisionReason=? WHERE id=?", (state, reason, claim_id))

def set_item_claims_state(c, item_id, old_states, state, reason):
    marks = ",".join("?" * len(old_states))
    c.execute(f"UPDATE claims SET reviewState=?,decisionReason=? WHERE itemId=? AND reviewState IN ({marks})", (state, reason, item_id, *old_states))

def set_linked_claims_state(c, lost_id, item_id, old_state, state, reason):
    c.execute("UPDATE claims SET reviewState=?,decisionReason=? WHERE lostItemId=? AND itemId=? AND reviewState=?", (state, reason, lost_id, item_id, old_state))

def pending_count(c, item_id):
    return c.execute("SELECT count(*) FROM claims WHERE itemId=? AND reviewState=?", (item_id, REQUEST)).fetchone()[0]

def has_pending_claim(c, item_id, owner_id):
    return c.execute("SELECT 1 FROM claims WHERE itemId=? AND ownerId=? AND reviewState=?", (item_id, owner_id, REQUEST)).fetchone() is not None

def approved_claim(c, item_id):
    return c.execute("SELECT * FROM claims WHERE itemId=? AND reviewState=?", (item_id, APPROVED)).fetchone()

def lost_item_has_approval(c, lost_id):
    return c.execute("SELECT 1 FROM claims WHERE lostItemId=? AND reviewState=?", (lost_id, APPROVED)).fetchone() is not None

def found_items_pending_for(c, lost_id):
    return [row["itemId"] for row in c.execute("SELECT DISTINCT itemId FROM claims WHERE lostItemId=? AND reviewState=?", (lost_id, REQUEST))]

# ── 歷程 ──
def add_history(c, actor_id, at, old, new, action, reason=""):
    before = old if old is not None else {"name": None, "place": None, "status": None}
    _insert(c, "history", {"itemId": new["id"], "actorId": actor_id, "changedAt": at, "action": action, "reason": reason,
                           "oldName": before["name"], "newName": new["name"], "oldPlace": before["place"], "newPlace": new["place"],
                           "oldStatus": before["status"], "newStatus": new["status"]})

def history_for_item(c, item_id):
    return c.execute("SELECT history.*, users.username AS actor FROM history JOIN users ON users.id=history.actorId WHERE itemId=? ORDER BY history.id DESC", (item_id,)).fetchall()

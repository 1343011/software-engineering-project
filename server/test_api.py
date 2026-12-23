import concurrent.futures, json, re, tempfile, threading, unittest, secrets
import urllib.request, urllib.error
from pathlib import Path
import database, rules, server, shared
class Integration(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.tmp=tempfile.TemporaryDirectory(); database.DB=Path(cls.tmp.name)/"test.db";database.init()
        with database.connect() as c:rules.add_user(c,"admin","test-pass-123","admin")
        cls.http=server.ThreadingHTTPServer(("127.0.0.1",0),server.Handler)
        cls.thread=threading.Thread(target=cls.http.serve_forever,daemon=True);cls.thread.start()
        cls.base="http://127.0.0.1:"+str(cls.http.server_port)
    @classmethod
    def tearDownClass(cls):cls.http.shutdown();cls.http.server_close();cls.tmp.cleanup()
    def call(self,path,body=None,token=None,expect=200):
        req=urllib.request.Request(self.base+path,data=json.dumps(body).encode() if body is not None else None,headers={"Content-Type":"application/json",**({"X-Guest-Key":token[6:]} if token and token.startswith("guest:") else {"Authorization":"Bearer "+token} if token else {})})
        try:
            with urllib.request.urlopen(req) as r:status=r.status;data=json.load(r)
        except urllib.error.HTTPError as e:status=e.code;data=json.load(e)
        self.assertEqual(status,expect,data);return data
    def device(self):return "guest:"+secrets.token_urlsafe(32)
    def test_guest_privacy_and_admin_only(self):
        a,b=self.device(),self.device()
        self.assertIsInstance(self.call("/items"),list)
        self.call("/register",{"username":"student","password":"test-pass-123"},expect=404)
        self.call("/login",{"username":"student","password":"test-pass-123"},expect=401)
        self.call("/my/items",expect=401)
        self.call("/my/items",token="guest:fake",expect=401)
        self.assertEqual(self.call("/my/items",token=a),[])
        item={"type":"遺失","name":"證件","place":"教學大樓","category":"證件","timeMillis":shared.now(),"contact":"guest@example.test"}
        self.call("/items",item,expect=401)
        iid=self.call("/items",item,a)["id"]
        self.assertEqual(self.call("/my/items",token=a)[0]["id"],iid)
        self.assertEqual(self.call("/my/items",token=b),[])
        self.call(f"/my/items/{iid}/withdraw",{},b,403)
        self.call("/admin/items",token=a,expect=401)
        admin=self.call("/login",{"username":"admin","password":"test-pass-123"})["token"]
        self.call("/my/items",token=admin,expect=401)
        self.assertTrue(any(x["id"]==iid for x in self.call("/admin/items",token=admin)))
        self.call("/logout",{},admin)
        self.call("/admin/items",token=admin,expect=401)
        # Device secret remains valid after app restart; server stores only its hash.
        self.assertEqual(self.call("/my/items",token=a)[0]["id"],iid)
        with database.connect() as c:
            self.assertFalse(c.execute("SELECT 1 FROM guest_keys WHERE keyHash=?",(a[6:],)).fetchone())
    def test_admin_cannot_edit_publisher_item(self):
        owner, other = self.device(), self.device()
        admin = self.call("/login",{"username":"admin","password":"test-pass-123"})["token"]
        item = {"type":"遺失","name":"原名稱","place":"原地點","category":"其他","timeMillis":shared.now(),"contact":"owner@example.test"}
        iid = self.call("/items", item, owner)["id"]
        change = {"oldName":"原名稱","oldPlace":"原地點","oldStatus":shared.WAIT,"name":"新名稱","place":"新地點"}
        self.call(f"/admin/items/{iid}/edit", change, admin, 403)
        self.call(f"/my/items/{iid}/edit", change, admin, 401)
        self.call(f"/my/items/{iid}/edit", change, other, 403)
        before = next(x for x in self.call("/items") if x["id"]==iid)
        self.assertEqual((before["name"],before["place"]),("原名稱","原地點"))
        self.call(f"/my/items/{iid}/edit", change, owner)
        after = next(x for x in self.call("/items") if x["id"]==iid)
        self.assertEqual((after["name"],after["place"]),("新名稱","新地點"))

    def test_photo_and_admin_withdraw(self):
        import base64, io
        from PIL import Image
        finder, owner = self.device(),self.device()
        admin=self.call("/login",{"username":"admin","password":"test-pass-123"})["token"]
        payload={"type":"拾獲","name":"證件","place":"圖書館","category":"證件","timeMillis":shared.now(),"custody":"招領處","contact":"finder@example.test"}
        fake=base64.b64encode(b"\xff\xd8\xfffake\xff\xd9").decode()
        self.call("/items",{**payload,"photo":fake},finder,400)
        buf=io.BytesIO();Image.new("RGB",(16,16),"green").save(buf,format="JPEG")
        iid=self.call("/items",{**payload,"photo":base64.b64encode(buf.getvalue()).decode()},finder)["id"]
        def photo(path,token=None,expect=200):
            req=urllib.request.Request(self.base+path,headers={"Authorization":"Bearer "+token} if token else {})
            try:
                with urllib.request.urlopen(req) as res:
                    self.assertEqual(res.status,expect);self.assertEqual(res.read(),buf.getvalue())
            except urllib.error.HTTPError as e:self.assertEqual(e.code,expect)
        photo(f"/photo/{iid}")
        photo(f"/admin/items/{iid}/photo",expect=401)
        cid=self.call("/claims",{"itemId":iid,"contact":"owner@example.test","reason":"有標記"},owner)["id"]
        self.call(f"/admin/items/{iid}/withdraw",{"expected":shared.REVIEW,"reason":"含個資"},finder,401)
        self.call(f"/admin/items/{iid}/withdraw",{"expected":shared.WAIT,"reason":"含個資"},admin,409)
        self.call(f"/admin/items/{iid}/withdraw",{"expected":shared.REVIEW,"reason":""},admin,400)
        self.call(f"/admin/items/{iid}/withdraw",{"expected":shared.REVIEW,"reason":"含個資"},admin)
        self.assertFalse(any(x["id"]==iid for x in self.call("/items")))
        self.assertIsNone(next(x for x in self.call("/my/items",token=finder) if x["id"]==iid)["photoPath"])
        self.assertEqual(next(x for x in self.call("/my/claims",token=owner) if x["id"]==cid)["reviewState"],shared.CANCELLED)
        photo(f"/photo/{iid}",expect=404)
        photo(f"/admin/items/{iid}/photo",admin)
        self.assertEqual(next(x for x in self.call("/admin/items",token=admin) if x["id"]==iid)["photoPath"],f"/admin/items/{iid}/photo")
        h=self.call(f"/admin/items/{iid}/history",token=admin)[0]
        self.assertEqual((h["action"],h["reason"]),("管理者下架","含個資"))
    def test_withdraw_linked_and_ready(self):
        a,b=self.device(),self.device()
        admin=self.call("/login",{"username":"admin","password":"test-pass-123"})["token"]
        lost={"type":"遺失","name":"藍筆","place":"教室","category":"文具","timeMillis":shared.now(),"contact":"a@example.test"}
        lid=self.call("/items",lost,a)["id"]
        fid=self.call("/items",{**lost,"type":"拾獲","custody":"系辦","contact":"b@example.test"},b)["id"]
        payload={"itemId":fid,"contact":"a@example.test","reason":"有字樣","lostItemId":lid}
        cid=self.call("/claims",payload,a)["id"]
        self.call(f"/admin/items/{lid}/withdraw",{"expected":shared.WAIT,"reason":"公告不適當"},admin)
        self.assertEqual(next(x for x in self.call("/items") if x["id"]==fid)["status"],shared.WAIT)
        old=next(x for x in self.call("/my/claims",token=a) if x["id"]==cid)
        self.assertEqual((old["reviewState"],old["lostItemId"]),(shared.CANCELLED,lid))
        cid=self.call("/claims",{**payload,"lostItemId":0},a)["id"]
        self.call(f"/admin/claims/{cid}/decide",{"approve":True},admin)
        self.call(f"/admin/items/{fid}/withdraw",{"expected":shared.READY,"reason":"停止交還"},admin)
        claim=next(x for x in self.call("/my/claims",token=a) if x["id"]==cid)
        self.assertEqual(claim["reviewState"],shared.CANCELLED)
        self.assertNotIn("pickup",claim)
    def test_three_roles_and_atomic_approval(self):
        finder=self.device()
        owner1=self.device()
        owner2=self.device()
        admin=self.call("/login",{"username":"admin","password":"test-pass-123"})["token"]
        item={"type":"拾獲","name":"黑色雨傘","place":"圖書館","category":"雨具","timeMillis":shared.now(),"custody":"招領處","contact":"finder@example.test"}
        i=self.call("/items",item,finder)["id"]
        public=next(x for x in self.call("/items",token=owner1) if x["id"]==i);self.assertEqual(public["id"],i);self.assertIsNone(public["contact"]);self.assertIsNone(public["custody"])
        self.assertEqual(self.call("/my/items",token=owner1),[])
        self.assertEqual(self.call("/my/items",token=finder)[0]["id"],i)
        self.call("/admin/items",token=owner1,expect=401)
        self.call("/claims",{"itemId":i,"contact":"finder@example.test","reason":"誤操作"},finder,expect=409)
        c1=self.call("/claims",{"itemId":i,"contact":"one@example.test","reason":"有標記"},owner1)["id"]
        self.call("/claims",{"itemId":i,"contact":"one@example.test","reason":"重複"},owner1,expect=409)
        c2=self.call("/claims",{"itemId":i,"contact":"two@example.test","reason":"相似"},owner2)["id"]
        self.assertEqual(next(x for x in self.call("/items") if x["id"]==i)["status"],shared.REVIEW)
        self.assertEqual(len(self.call("/my/claims",token=owner1)),1)
        def approve(cid):
            req=urllib.request.Request(self.base+f"/admin/claims/{cid}/decide",data=json.dumps({"approve":True}).encode(),headers={"Content-Type":"application/json","Authorization":"Bearer "+admin})
            try:
                with urllib.request.urlopen(req) as r:return r.status
            except urllib.error.HTTPError as e:return e.code
        with concurrent.futures.ThreadPoolExecutor() as ex:statuses=list(ex.map(approve,[c1,c2]))
        self.assertEqual(sorted(statuses),[200,409])
        approved=self.call("/my/claims",token=owner1)[0] if statuses[0]==200 else self.call("/my/claims",token=owner2)[0]
        self.assertEqual(approved["pickup"],"招領處")
        self.call(f"/admin/items/{i}/return",{"expected":shared.READY,"reason":"現場交還"},admin)
        self.assertEqual(next(x for x in self.call("/items") if x["id"]==i)["status"],shared.DONE)
        self.assertGreaterEqual(len(self.call(f"/admin/items/{i}/history",token=admin)),5)
        self.call("/claims",{"itemId":i,"contact":"two@example.test","reason":"結案"},owner2,expect=409)
        self.call(f"/admin/items/{i}/reopen",{"expected":shared.DONE,"reason":"更正"},admin)
        self.assertEqual(next(x for x in self.call("/items") if x["id"]==i)["status"],shared.WAIT)
        self.assertEqual(len(self.call("/my/claims",token=owner1)),1)
    def test_z_linked_notices_and_ownership(self):
        finder=self.device()
        owner=self.device()
        other=self.device()
        admin=self.call("/login",{"username":"admin","password":"test-pass-123"})["token"]
        lost={"type":"遺失","name":"藍色水壺","place":"教學大樓","category":"其他","timeMillis":shared.now(),"contact":"owner@example.test"}
        l=self.call("/items",lost,owner)["id"]
        self.call(f"/my/items/{l}/withdraw",{},other,403)
        self.call(f"/my/items/{l}/edit",{"oldName":lost["name"],"oldPlace":lost["place"],"oldStatus":shared.WAIT,"name":"藍色保溫瓶","place":"教學大樓"},owner)
        found={**lost,"type":"拾獲","custody":"招領處","sourceLostId":l,"contact":"finder@example.test"}
        f=self.call("/items",found,finder)["id"]
        claim={"itemId":f,"contact":"owner@example.test","reason":"瓶底有貼紙","lostItemId":l}
        self.call("/claims",claim,other,409)
        cid=self.call("/claims",claim,owner)["id"]
        self.call(f"/my/claims/{cid}/cancel",{},other,403)
        self.call(f"/my/claims/{cid}/cancel",{},owner)
        cid=self.call("/claims",claim,owner)["id"]
        cid2=self.call("/claims",{**claim,"lostItemId":0},other)["id"]
        self.call(f"/admin/claims/{cid}/decide",{"approve":True},admin)
        self.assertTrue(self.call("/my/claims",token=other)[0]["waitingOther"])
        self.call(f"/my/items/{l}/close",{},owner,409)
        self.call(f"/admin/items/{f}/return",{"expected":shared.READY,"reason":"已核對交還"},admin)
        row=next(x for x in self.call("/my/items",token=owner) if x["id"]==l)
        self.assertEqual((row["status"],row["closedByFoundId"]),(shared.DONE,f))
        self.call(f"/admin/items/{f}/reopen",{"expected":shared.DONE,"reason":"更正"},admin)
        self.assertEqual(next(x for x in self.call("/my/items",token=owner) if x["id"]==l)["status"],shared.WAIT)
        self.call(f"/my/items/{l}/close",{},owner)
        w=self.call("/items",lost,owner)["id"]
        self.call(f"/my/items/{w}/withdraw",{},owner)
        self.assertNotIn(w,[x["id"] for x in self.call("/items")])
        self.assertEqual(next(x for x in self.call("/my/items",token=owner) if x["id"]==w)["status"],shared.WITHDRAWN)
    def test_reopen_rejects_stale_expected_status(self):
        _,owner,_,admin,_,_,lid,fid,cid=self.linked_fixture()
        self.call(f"/admin/claims/{cid}/decide",{"approve":True},admin)
        self.call(f"/admin/items/{fid}/return",{"expected":shared.READY,"reason":"已交還"},admin)
        self.call(f"/admin/items/{fid}/reopen",{"expected":shared.READY,"reason":"過時操作"},admin,409)
        self.assertEqual(next(i for i in self.call("/items") if i["id"]==fid)["status"],shared.DONE)
        self.call(f"/admin/items/{fid}/reopen",{"expected":shared.DONE,"reason":"更正"},admin)
        self.assertEqual(next(i for i in self.call("/items") if i["id"]==fid)["status"],shared.WAIT)
    def linked_fixture(self):
        finder, owner, other = self.device(), self.device(), self.device()
        admin = self.call("/login", {"username":"admin","password":"test-pass-123"})["token"]
        lost={"type":"遺失","name":"測試雨傘","place":"圖書館","category":"雨具","timeMillis":shared.now(),"contact":"qa@example.test"}
        lid=self.call("/items",lost,owner)["id"]
        found={**lost,"type":"拾獲","custody":"系辦"}
        fid=self.call("/items",found,finder)["id"]
        cid=self.call("/claims",{"itemId":fid,"lostItemId":lid,"contact":"qa@example.test","reason":"測試關聯"},owner)["id"]
        return finder,owner,other,admin,lost,found,lid,fid,cid
    def assert_link_closed(self,owner,admin,lid,fid,cid,found_state):
        claim=next(c for c in self.call("/my/claims",token=owner) if c["id"]==cid)
        self.assertEqual(claim["reviewState"],shared.CANCELLED)
        self.assertEqual(claim["lostItemId"],lid)
        self.assertTrue(claim["decisionReason"])
        self.assertNotIn("pickup",claim)
        item=next(i for i in self.call("/admin/items",token=admin) if i["id"]==fid)
        self.assertEqual(item["status"],found_state)
        h=self.call(f"/admin/items/{fid}/history",token=admin)[0]
        self.assertEqual(h["action"],"關聯公告結案，認領申請結案")
        self.assertEqual(h["newStatus"],found_state)
        self.assertTrue(h["reason"])
        self.call(f"/admin/claims/{cid}/decide",{"approve":True},admin,409)
    def test_self_found_closes_linked_request(self):
        _,owner,other,admin,_,_,lid,fid,cid=self.linked_fixture()
        self.call(f"/my/items/{lid}/close",{},other,403)
        self.call(f"/my/items/{lid}/close",{},owner)
        self.assertEqual(next(i for i in self.call("/my/items",token=owner) if i["id"]==lid)["status"],shared.DONE)
        self.assert_link_closed(owner,admin,lid,fid,cid,shared.WAIT)
    def test_self_found_preserves_other_pending_claim(self):
        _,owner,other,admin,_,_,lid,fid,cid=self.linked_fixture()
        oid=self.call("/claims",{"itemId":fid,"contact":"qa2@example.test","reason":"其他申請"},other)["id"]
        self.call(f"/my/items/{lid}/close",{},owner)
        self.assert_link_closed(owner,admin,lid,fid,cid,shared.REVIEW)
        self.assertEqual(next(c for c in self.call("/my/claims",token=other) if c["id"]==oid)["reviewState"],shared.REQUEST)
        self.call(f"/admin/claims/{oid}/decide",{"approve":True},admin)
    def test_withdraw_and_admin_return_lost_close_linked_requests(self):
        for action in ("withdraw","return"):
            with self.subTest(action=action):
                _,owner,_,admin,_,_,lid,fid,cid=self.linked_fixture()
                if action=="withdraw":
                    self.call(f"/my/items/{lid}/withdraw",{},owner)
                else:
                    self.call(f"/admin/items/{lid}/return",{"expected":shared.WAIT,"reason":"現場確認找回"},admin)
                self.assert_link_closed(owner,admin,lid,fid,cid,shared.WAIT)
    def test_linked_return_closes_alternative_linked_requests(self):
        finder,owner,_,admin,_,found,lid,fid,cid=self.linked_fixture()
        fid2=self.call("/items",found,finder)["id"]
        cid2=self.call("/claims",{"itemId":fid2,"lostItemId":lid,"contact":"qa@example.test","reason":"另一可能物品"},owner)["id"]
        self.call(f"/admin/claims/{cid}/decide",{"approve":True},admin)
        self.call(f"/my/items/{lid}/close",{},owner,409)
        self.call(f"/my/items/{lid}/withdraw",{},owner,409)
        self.call(f"/admin/items/{fid}/return",{"expected":shared.READY,"reason":"已完成交還"},admin)
        self.assert_link_closed(owner,admin,lid,fid2,cid2,shared.WAIT)
        self.assertEqual(next(c for c in self.call("/my/claims",token=owner) if c["id"]==cid)["reviewState"],shared.CLOSED)
    def test_direct_return_records_recipient(self):
        finder=self.device();admin=self.call("/login",{"username":"admin","password":"test-pass-123"})["token"]
        iid=self.call("/items",{"type":"拾獲","name":"水壺","place":"圖書館","category":"其他","timeMillis":shared.now(),"custody":"系辦","contact":"qa@example.test"},finder)["id"]
        body={"expected":shared.WAIT,"reason":"出示學生證並說出特徵"}
        self.call(f"/admin/items/{iid}/return",body,admin,400)
        self.call(f"/admin/items/{iid}/return",{**body,"recipient":"  "},admin,400)
        self.assertEqual(next(x for x in self.call("/items") if x["id"]==iid)["status"],shared.WAIT)
        self.call(f"/admin/items/{iid}/return",{**body,"recipient":"王同學"},admin)
        h=self.call(f"/admin/items/{iid}/history",token=admin)[0]
        self.assertEqual((h["newStatus"],h["reason"]),(shared.DONE,"領取人：王同學；核對說明：出示學生證並說出特徵"))
        self.assertNotIn("王同學",json.dumps([self.call("/items"),self.call("/my/items",token=finder)],ensure_ascii=False))
    def login(self,password,device=None,expect=200):
        req=urllib.request.Request(self.base+"/login",data=json.dumps({"username":"admin","password":password}).encode(),headers={"X-Guest-Key":device} if device else {})
        try:
            with urllib.request.urlopen(req) as r:status=r.status;data=json.load(r)
        except urllib.error.HTTPError as e:status=e.code;data=json.load(e)
        self.assertEqual(status,expect,data);return data.get("token")
    def test_admin_denied_keeps_session(self):
        iid=self.call("/items",{"type":"遺失","name":"外套","place":"圖書館","category":"衣物","timeMillis":shared.now(),"contact":"qa@example.test"},self.device())["id"]
        admin=self.login("test-pass-123")
        self.call(f"/admin/items/{iid}/edit",{},admin,403)
        self.call("/admin/items",token=admin) # 被拒後登入仍有效
        with database.connect() as c:c.execute("UPDATE sessions SET expires=0 WHERE token=?",(rules.token_hash(admin),))
        self.call("/admin/items",token=admin,expect=401)
    def test_query_does_not_create_guest(self):
        def users():
            with database.connect() as c:return c.execute("SELECT count(*) FROM users").fetchone()[0]
        d=self.device();n=users()
        self.assertEqual((self.call("/my/items",token=d),self.call("/my/claims",token=d)),([],[]))
        self.assertEqual(users(),n)
        iid=self.call("/items",{"type":"遺失","name":"帽子","place":"圖書館","category":"衣物","timeMillis":shared.now(),"contact":"qa@example.test"},d)["id"]
        self.assertEqual(users(),n+1)
        self.assertEqual([x["id"] for x in self.call("/my/items",token=d)],[iid])
        other=self.device();self.call(f"/my/items/{iid}/withdraw",{},other,403);self.assertEqual(users(),n+1)
    def test_login_limit_does_not_lock_known_device(self):
        mine,stranger=secrets.token_urlsafe(32),secrets.token_urlsafe(32)
        self.login("test-pass-123",mine)
        try:
            for _ in range(5):self.login("wrong-pass",stranger,401)
            self.login("test-pass-123",stranger,429)
            self.login("test-pass-123",secrets.token_urlsafe(32),429) # 更換識別碼無法規避限制
            self.login("test-pass-123",None,429)
            self.login("test-pass-123",mine)                          # 管理者原裝置不受影響
            for _ in range(5):self.login("wrong-pass",mine,401)
            self.login("test-pass-123",mine,429)                      # 原裝置連續輸錯同樣受限
        finally:
            with database.connect() as c:c.execute("DELETE FROM login_attempts")
    def test_contact_rule(self):
        # 案例須與 App 的 ContactRuleTest 相同。
        for ok in ("a@b.tw","1234567","03-9357400","(03) 935-7400","+886 912 345 678"):
            self.assertEqual(shared.contact({"contact":ok}),ok)
        for bad in ("","abc","a@b","a b@c.tw","123456","12-34-56","-------","0912345678a","1234567890123456789012345"):
            with self.subTest(bad), self.assertRaises(shared.ApiError): shared.contact({"contact":bad})
    def test_app_uses_same_definitions(self):
        java=(Path(__file__).parents[1]/"app/src/main/java/com/example/campuslostfound/Status.java").read_text(encoding="utf-8")
        app=dict(re.findall(r'\b([A-Z]+) = "([^"]+)"',java))
        names=("LOST","FOUND","WAIT","REVIEW","READY","DONE","WITHDRAWN","REQUEST","APPROVED","REJECTED","CLOSED","CANCELLED")
        self.assertEqual(app,{n:getattr(shared,n) for n in names})
    def test_layers_are_separated(self):
        here=Path(__file__).parent
        for name in ("rules.py","server.py"):
            self.assertNotRegex((here/name).read_text(encoding="utf-8"),r"\.execute\(|sqlite3")
        self.assertNotRegex((here/"rules.py").read_text(encoding="utf-8"),r"http\.server|send_response")
        self.assertNotRegex((here/"database.py").read_text(encoding="utf-8"),r"fail\(|import rules")
    def test_demo_data(self):
        import demo_data
        from collections import Counter
        original=database.DB; path=Path(self.tmp.name)/"demo.db"
        try:
            demo_data.seed(path,"test-pass-123")
            with database.connect() as c:
                states=Counter(r["status"] for r in c.execute("SELECT status FROM items"))
                self.assertEqual(states,{shared.WAIT:5,shared.REVIEW:1,shared.READY:1,shared.DONE:2,shared.WITHDRAWN:1})
                self.assertFalse(c.execute("SELECT 1 FROM items WHERE id NOT IN (SELECT itemId FROM history)").fetchone())
            with self.assertRaises(SystemExit): demo_data.seed(path,"test-pass-123")
        finally: database.DB=original
if __name__=="__main__":unittest.main(verbosity=2)

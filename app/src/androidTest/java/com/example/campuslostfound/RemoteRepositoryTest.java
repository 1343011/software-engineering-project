package com.example.campuslostfound;

import static org.junit.Assert.*;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import org.junit.*;
import org.junit.runner.RunWith;

/** 以裝置內的假伺服器驗證資料存取層；設定存在獨立檔案，不影響 App 原有資料。 */
@RunWith(AndroidJUnit4.class)
public class RemoteRepositoryTest {
    private Context context;
    private ServerSocket socket;
    private RemoteRepository repository;
    private volatile int status = 200;
    private volatile String body = "[]", request = "";

    @Before public void start() throws Exception {
        context = new ContextWrapper(InstrumentationRegistry.getInstrumentation().getTargetContext()) {
            @Override public Context getApplicationContext() { return this; }
            @Override public SharedPreferences getSharedPreferences(String name, int mode) { return super.getSharedPreferences("test_" + name, mode); }
        };
        socket = new ServerSocket(0, 5, InetAddress.getByName("127.0.0.1"));
        Thread server = new Thread(() -> { while (!socket.isClosed()) try (Socket s = socket.accept()) { reply(s); } catch (IOException ignored) {} });
        server.setDaemon(true);
        server.start();
        context.getSharedPreferences("shared_service", 0).edit().putString("url", "http://127.0.0.1:" + socket.getLocalPort())
                .putString("token", "t").putString("role", "admin").commit();
        repository = new RemoteRepository(context);
    }
    @After public void stop() throws Exception {
        socket.close();
        for (String name : new String[]{"shared_service", "guest_identity"}) {
            context.getSharedPreferences(name, 0).edit().clear().commit();
            InstrumentationRegistry.getInstrumentation().getTargetContext().deleteSharedPreferences("test_" + name);
        }
    }
    private void reply(Socket s) throws IOException {
        BufferedReader in = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.ISO_8859_1));
        StringBuilder head = new StringBuilder();
        for (String line = in.readLine(); line != null && !line.isEmpty(); line = in.readLine()) head.append(line).append('\n');
        request = head.toString();
        byte[] data = body.getBytes(StandardCharsets.UTF_8);
        s.getOutputStream().write(("HTTP/1.1 " + status + " X\r\nContent-Type: application/json\r\nConnection: close\r\nContent-Length: " + data.length + "\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
        s.getOutputStream().write(data);
    }

    @Test public void readsSharedFields() {
        body = "[{\"id\":7,\"type\":\"拾獲\",\"name\":\"雨傘\",\"place\":\"圖書館\",\"category\":\"雨具\",\"status\":\"審核中\",\"timeMillis\":123,\"photoPath\":\"/photo/7\",\"custody\":null,\"contact\":null}]";
        Item i = repository.items("/items").get(0);
        assertEquals(7, i.id);
        assertEquals(Status.FOUND, i.type);
        assertEquals(Status.REVIEW, i.status);
        assertEquals(repository.url() + "/photo/7", i.photoPath);
        assertNull(i.publisherContact);
        assertTrue(request.contains("X-Guest-Key: "));
        assertFalse(request.contains("Authorization"));
    }
    @Test public void keepsLoginWhenDeniedButClearsWhenExpired() {
        body = "{\"error\":\"不允許\"}";
        status = 403;
        assertEquals("不允許", assertThrows(IllegalStateException.class, () -> repository.items("/admin/items")).getMessage());
        assertTrue(request.contains("Authorization: Bearer t"));
        assertTrue(repository.admin());
        status = 401;
        assertThrows(IllegalStateException.class, () -> repository.items("/admin/items"));
        assertFalse(repository.admin());
    }
}

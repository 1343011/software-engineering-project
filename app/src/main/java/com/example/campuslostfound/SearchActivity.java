
package com.example.campuslostfound;

import android.os.Bundle;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;

public class SearchActivity extends AppCompatActivity {

    private EditText editKeyword;
    private Spinner spinnerType;
    private Spinner spinnerTime;
    private TextView tvResultCount;
    private ListView listResults;

    private final ExecutorService executor =
            Executors.newSingleThreadExecutor();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_search);

        editKeyword = findViewById(R.id.editKeyword);
        spinnerType = findViewById(R.id.spinnerType);
        spinnerTime = findViewById(R.id.spinnerTime);
        tvResultCount = findViewById(R.id.tvResultCount);
        listResults = findViewById(R.id.listResults);

        Button btnSearch = findViewById(R.id.btnSearch);

        String[] types = {"全部", "遺失", "拾獲"};

        ArrayAdapter<String> typeAdapter =
                new ArrayAdapter<>(this,
                        android.R.layout.simple_spinner_item,
                        types);

        typeAdapter.setDropDownViewResource(
                android.R.layout.simple_spinner_dropdown_item);

        spinnerType.setAdapter(typeAdapter);

        String[] times = {
                "不限時間", "今天", "最近七天", "最近三十天"
        };

        ArrayAdapter<String> timeAdapter =
                new ArrayAdapter<>(this,
                        android.R.layout.simple_spinner_item,
                        times);

        timeAdapter.setDropDownViewResource(
                android.R.layout.simple_spinner_dropdown_item);

        spinnerTime.setAdapter(timeAdapter);

        btnSearch.setOnClickListener(v -> searchItems());
    }

    @Override
    protected void onResume() {
        super.onResume();
        searchItems();
    }

    private void searchItems() {

        String keyword = editKeyword.getText()
                .toString().trim().toLowerCase(Locale.ROOT);

        String type = spinnerType
                .getSelectedItem().toString();

        String time = spinnerTime
                .getSelectedItem().toString();

        Calendar calendar = Calendar.getInstance();

        calendar.set(Calendar.HOUR_OF_DAY, 0);
        calendar.set(Calendar.MINUTE, 0);
        calendar.set(Calendar.SECOND, 0);
        calendar.set(Calendar.MILLISECOND, 0);

        if (time.equals("最近七天")) {
            calendar.add(Calendar.DAY_OF_YEAR, -6);
        } else if (time.equals("最近三十天")) {
            calendar.add(Calendar.DAY_OF_YEAR, -29);
        }

        long startTime = time.equals("不限時間")
                ? Long.MIN_VALUE
                : calendar.getTimeInMillis();

        executor.execute(() -> {
            try {

                List<Item> items = AppDatabase
                        .get(this).itemDao().getAll();

                ArrayList<String> results = new ArrayList<>();

                SimpleDateFormat formatter =
                        new SimpleDateFormat(
                                "yyyy/MM/dd HH:mm",
                                Locale.TAIWAN);

                for (Item item : items) {

                    String name = item.name == null
                            ? "" : item.name;

                    String place = item.place == null
                            ? "" : item.place;

                    boolean keywordMatch =
                            name.toLowerCase(Locale.ROOT)
                                    .contains(keyword)
                                    || place.toLowerCase(Locale.ROOT)
                                    .contains(keyword);

                    boolean typeMatch =
                            type.equals("全部")
                                    || type.equals(item.type);

                    boolean timeMatch =
                            time.equals("不限時間")
                                    || (item.timeMillis >= startTime
                                    && item.timeMillis <= System.currentTimeMillis());

                    if (keywordMatch && typeMatch && timeMatch) {

                        String date = formatter.format(
                                new Date(item.timeMillis));

                        results.add(
                                "物品：" + name
                                        + "\n類別：" + item.type
                                        + "\n地點：" + place
                                        + "\n時間：" + date
                                        + "\n狀態：" + item.status
                        );
                    }
                }

                runOnUiThread(() -> {

                    if (isFinishing() || isDestroyed()) return;

                    ArrayAdapter<String> adapter =
                            new ArrayAdapter<>(
                                    this,
                                    android.R.layout.simple_list_item_1,
                                    results);

                    listResults.setAdapter(adapter);

                    tvResultCount.setText(
                            "搜尋結果：" + results.size() + " 筆");

                    if (results.isEmpty()) {
                        tvResultCount.setText("找不到符合條件的物品");
                    }
                });

            } catch (Exception e) {
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;

                    listResults.setAdapter(null);
                    tvResultCount.setText("讀取資料失敗");

                    Toast.makeText(this,
                            "無法讀取物品資料",
                            Toast.LENGTH_SHORT).show();
                });
            }
        });
    }

    @Override
    protected void onDestroy() {
        executor.shutdownNow();
        super.onDestroy();
    }
}

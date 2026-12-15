package com.example.campuslostfound;

import android.app.DatePickerDialog;
import android.app.TimePickerDialog;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.RadioGroup;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Locale;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.concurrent.Executors;

public class PublishActivity extends AppCompatActivity {

    private EditText mEditTextName;
    private EditText mEditTextTime;
    private EditText mEditTextPlace;
    private RadioGroup radioGroup;
    private ImageView imageView;

    private Calendar mCalendar;   // 選到的時間，還沒選就是 null
    private Uri mPhotoUri;        // 選到的照片，還沒選就是 null
    private ActivityResultLauncher<String> mPhotoLauncher;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_publish);

        mEditTextName = findViewById(R.id.editTextName);
        mEditTextTime = findViewById(R.id.editTextTime);
        mEditTextPlace = findViewById(R.id.editTextPlace);
        radioGroup = findViewById(R.id.radioGroup);
        imageView = findViewById(R.id.imageView);

        mPhotoLauncher = registerForActivityResult(
                new ActivityResultContracts.GetContent(), uri -> {
                    if (uri != null) {
                        mPhotoUri = uri;
                        imageView.setImageURI(uri);
                    }
                });
    }

    // 選擇照片
    public void pick(View v) {
        mPhotoLauncher.launch("image/*");
    }

    // 選擇時間：先選日期，再選時間
    public void pickTime(View v) {
        Calendar now = Calendar.getInstance();
        new DatePickerDialog(this, (dateView, year, month, day) -> {
            new TimePickerDialog(this, (timeView, hour, minute) -> {
                mCalendar = Calendar.getInstance();
                mCalendar.set(year, month, day, hour, minute);
                mCalendar.set(Calendar.SECOND, 0);
                SimpleDateFormat format =
                        new SimpleDateFormat("yyyy/MM/dd HH:mm", Locale.TAIWAN);
                mEditTextTime.setText(format.format(mCalendar.getTime()));
            }, now.get(Calendar.HOUR_OF_DAY), now.get(Calendar.MINUTE), true).show();
        }, now.get(Calendar.YEAR), now.get(Calendar.MONTH),
                now.get(Calendar.DAY_OF_MONTH)).show();
    }

    // 送出
    // 開啟物品搜尋頁面
    public void openSearch(View v) {
        android.content.Intent intent =
                new android.content.Intent(
                        PublishActivity.this,
                        SearchActivity.class
                );

        startActivity(intent);
    }
    public void submit(View v) {
        String name = mEditTextName.getText().toString().trim();
        String place = mEditTextPlace.getText().toString().trim();

        if (radioGroup.getCheckedRadioButtonId() == -1) {
            Toast.makeText(this, "請選擇遺失或拾獲", Toast.LENGTH_SHORT).show();
            return;
        }
        if (name.isEmpty()) {
            mEditTextName.setError("請輸入物品名稱");
            return;
        }
        if (mCalendar == null) {
            Toast.makeText(this, "請選擇時間", Toast.LENGTH_SHORT).show();
            return;
        }
        if (mCalendar.getTimeInMillis() > System.currentTimeMillis()) {
            Toast.makeText(this, "時間不能晚於現在", Toast.LENGTH_SHORT).show();
            return;
        }
        if (place.isEmpty()) {
            mEditTextPlace.setError("請輸入地點");
            return;
        }

        // 資料還沒存，等組內決定存放位置後再接上
        Item item = new Item();
        item.type = radioGroup.getCheckedRadioButtonId() == R.id.radioLost ? "遺失" : "拾獲";
        item.name = name;
        item.timeMillis = mCalendar.getTimeInMillis();
        item.place = place;

        Executors.newSingleThreadExecutor().execute(() -> {
            try {
                if (mPhotoUri != null) {
                    item.photoPath = copyPhoto(mPhotoUri);
                }
                AppDatabase.get(this).itemDao().insert(item);
                runOnUiThread(() -> {
                    Toast.makeText(this, "發布成功", Toast.LENGTH_SHORT).show();
                    clearForm();
                });
            } catch (IOException e) {
                runOnUiThread(() ->
                        Toast.makeText(this, "照片儲存失敗", Toast.LENGTH_SHORT).show());
            }
        });
    }
    private String copyPhoto(Uri uri) throws IOException {
        File file = new File(getFilesDir(), "photo_" + System.currentTimeMillis() + ".jpg");
        try (InputStream in = getContentResolver().openInputStream(uri);
             OutputStream out = new FileOutputStream(file)) {
            byte[] buffer = new byte[8192];
            int n;
            while ((n = in.read(buffer)) > 0) {
                out.write(buffer, 0, n);
            }
        }
        return file.getAbsolutePath();
    }

    private void clearForm() {
        radioGroup.clearCheck();
        mEditTextName.setText("");
        mEditTextTime.setText("");
        mEditTextPlace.setText("");
        imageView.setImageDrawable(null);
        mCalendar = null;
        mPhotoUri = null;
    }
}
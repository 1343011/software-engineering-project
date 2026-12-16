
package com.example.campuslostfound;

import android.app.DatePickerDialog;
import android.app.TimePickerDialog;
import android.os.Bundle;
import android.util.Patterns;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Locale;

public class ClaimActivity extends KeyboardActivity {
    private int relatedLostId;

    private TextView tvItemId, tvItemName;

    private EditText editContact;
    private EditText editReason;
    private EditText editAppearance;
    private EditText editColor;
    private EditText editBrand;
    private EditText editSpecialMark;
    private EditText editLostTime;
    private EditText editLostPlace;

    private int itemId;
    private String itemName;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        WindowCompat.enableEdgeToEdge(getWindow());
        setContentView(R.layout.activity_claim);
        boolean light=(getResources().getConfiguration().uiMode & 0x30)!=0x20;
        WindowCompat.getInsetsController(getWindow(),getWindow().getDecorView()).setAppearanceLightStatusBars(light);
        WindowCompat.getInsetsController(getWindow(),getWindow().getDecorView()).setAppearanceLightNavigationBars(light);
        android.view.View root = findViewById(R.id.main);
        root.setFocusableInTouchMode(true);
        root.requestFocus();

        ViewCompat.setOnApplyWindowInsetsListener(
                findViewById(R.id.main), (v, insets) -> {

                    Insets systemBars = insets.getInsets(
                            WindowInsetsCompat.Type.systemBars());

                    Insets ime = insets.getInsets(
                            WindowInsetsCompat.Type.ime());

                    v.setPadding(
                            systemBars.left,
                            systemBars.top,
                            systemBars.right,
                            Math.max(systemBars.bottom, ime.bottom));

                    return insets;
                });

        // 綁定介面元件
        tvItemId = findViewById(R.id.tvItemId);
        tvItemName = findViewById(R.id.tvItemName);

        editContact = findViewById(R.id.editContact);
        if(savedInstanceState==null)editContact.setText(new RemoteRepository(this).lastContact());
        Button link=new com.google.android.material.button.MaterialButton(this,null,com.google.android.material.R.attr.materialButtonOutlinedStyle);
        link.setText("選擇我曾發布的遺失公告（選填）");
        link.setTextColor(androidx.core.content.ContextCompat.getColor(this,R.color.home_green));
        android.view.ViewGroup container=(android.view.ViewGroup)tvItemName.getParent();
        container.addView(link,container.indexOfChild(tvItemName)+1);
        TextView linkHelp=new TextView(this);linkHelp.setText("若之前有發布遺失公告，可連結該公告，交還時一併結案。沒有公告可直接申請。");
        linkHelp.setTextColor(androidx.core.content.ContextCompat.getColor(this,R.color.home_muted));
        linkHelp.setTextSize(14);container.addView(linkHelp,container.indexOfChild(link)+1);
        link.setOnClickListener(v->{link.setEnabled(false);new Thread(()->{
            try{java.util.List<Item> list=new java.util.ArrayList<>();for(Item x:new RemoteRepository(this).items("/my/items"))if("遺失".equals(x.type)&&Workflow.WAIT.equals(x.status))list.add(x);
                runOnUiThread(()->{if(isFinishing()||isDestroyed())return;link.setEnabled(true);
                    String[] rows=new String[list.size()+1];rows[0]="沒有／不連結遺失公告";int selected=0;
                    for(int k=0;k<list.size();k++){Item x=list.get(k);rows[k+1]="#"+x.id+" "+x.name+" · "+x.place;if(x.id==relatedLostId||relatedLostId==0&&x.id==getIntent().getIntExtra("related_lost_id",0))selected=k+1;}
                    final int[] choice={selected};
                    new com.google.android.material.dialog.MaterialAlertDialogBuilder(this).setTitle("選擇自己的遺失公告").setSingleChoiceItems(rows,selected,(d,w)->choice[0]=w)
                       .setPositiveButton("確認",(d,w)->{relatedLostId=choice[0]==0?0:list.get(choice[0]-1).id;link.setText(relatedLostId==0?"選擇我曾發布的遺失公告（選填）":"已選擇："+rows[choice[0]]);}).setNegativeButton("取消",null).show();
                });
            }catch(Exception e){runOnUiThread(()->{link.setEnabled(true);Toast.makeText(this,e.getMessage(),Toast.LENGTH_LONG).show();});}
        }).start();});
        editReason = findViewById(R.id.editReason);
        editAppearance = findViewById(R.id.editAppearance);
        editColor = findViewById(R.id.editColor);
        editBrand = findViewById(R.id.editBrand);
        editSpecialMark = findViewById(R.id.editSpecialMark);
        editLostTime = findViewById(R.id.editLostTime);
        editLostPlace = findViewById(R.id.editLostPlace);

        Button btnSubmitClaim =
                findViewById(R.id.btnSubmitClaim);

        // 接收搜尋頁面傳入的物品資訊
        itemId = getIntent().getIntExtra("itemId", -1);
        itemName = getIntent().getStringExtra("itemName");

        if (itemId > 0) {
            tvItemId.setText("物品編號：" + itemId);
        } else {
            tvItemId.setText("物品編號：尚未選擇");
        }

        if (itemName != null) {
            tvItemName.setText("物品名稱：" + itemName);
        } else {
            tvItemName.setText("物品名稱：尚未選擇");
        }

        findViewById(R.id.claimMore).setOnClickListener(v->{
            android.view.View optional=findViewById(R.id.claimOptional);
            boolean show=optional.getVisibility()!=android.view.View.VISIBLE;
            optional.setVisibility(show?android.view.View.VISIBLE:android.view.View.GONE);
            ((Button)v).setText(show?"收起補充資料":"補充更多特徵（選填）");
        });
        findViewById(R.id.claimBack).setOnClickListener(v->finish());
        for(EditText edit:new EditText[]{editReason,editAppearance,editColor,editBrand,editSpecialMark,editLostPlace}) edit.setImeHintLocales(android.os.LocaleList.forLanguageTags("zh-TW"));
        ViewCompat.requestApplyInsets(findViewById(R.id.main));
        // 點擊遺失時間，開啟日期選擇器
        editLostTime.setOnClickListener(
                v -> selectLostTime());

        // 點擊送出按鈕
        btnSubmitClaim.setOnClickListener(
                v -> submitClaim());
    }

    // 選擇遺失日期與時間
    private void selectLostTime() {

        Calendar now = Calendar.getInstance();

        DatePickerDialog datePickerDialog =
                new DatePickerDialog(this,
                        (dateView, year, month, day) -> {

                            TimePickerDialog timePickerDialog =
                                    new TimePickerDialog(this,
                                            (timeView, hour, minute) -> {

                                                Calendar selected = Calendar.getInstance();

                                                selected.set(year, month, day, hour, minute, 0);
                                                selected.set(Calendar.MILLISECOND, 0);

                                                if (selected.getTimeInMillis()
                                                        > System.currentTimeMillis()) {

                                                    Toast.makeText(this,
                                                            "遺失時間不能晚於現在",
                                                            Toast.LENGTH_SHORT).show();

                                                    return;
                                                }

                                                SimpleDateFormat format =
                                                        new SimpleDateFormat(
                                                                "yyyy/MM/dd HH:mm",
                                                                Locale.TAIWAN);

                                                editLostTime.setText(
                                                        format.format(selected.getTime()));

                                            }, now.get(Calendar.HOUR_OF_DAY),
                                            now.get(Calendar.MINUTE),
                                            true);

                            timePickerDialog.show();

                        }, now.get(Calendar.YEAR),
                        now.get(Calendar.MONTH),
                        now.get(Calendar.DAY_OF_MONTH));

        datePickerDialog.getDatePicker()
                .setMaxDate(System.currentTimeMillis());

        datePickerDialog.show();
    }

    // 處理認領申請
    private void submitClaim() {

        String contact =
                editContact.getText().toString().trim();

        String reason =
                editReason.getText().toString().trim();

        String appearance =
                editAppearance.getText().toString().trim();

        String color =
                editColor.getText().toString().trim();

        String brand =
                editBrand.getText().toString().trim();

        String specialMark =
                editSpecialMark.getText().toString().trim();

        String lostTime =
                editLostTime.getText().toString().trim();

        String lostPlace =
                editLostPlace.getText().toString().trim();

        // 檢查必填欄位
        if (contact.isEmpty()) {
            editContact.setError("請輸入聯絡方式");
            editContact.requestFocus();
            return;
        }

        // 檢查電子郵件或電話格式
        String phone = contact.replaceAll("[\\s()-]", "");

        boolean validEmail =
                Patterns.EMAIL_ADDRESS.matcher(contact).matches();

        boolean validPhone =
                phone.matches("\\+?[0-9]{8,15}");

        if (!validEmail && !validPhone) {
            editContact.setError("請輸入有效的電話或電子郵件");
            editContact.requestFocus();
            return;
        }

        if (reason.isEmpty()) {
            editReason.setError("請輸入申請說明");
            editReason.requestFocus();
            return;
        }

        if (itemId <= 0) {
            Toast.makeText(this,
                    "請先選擇要認領的物品",
                    Toast.LENGTH_SHORT).show();
            return;
        }


// 建立認領申請資料
        Claim claim = new Claim();

        claim.itemId = itemId;
        claim.lostItemId=relatedLostId;
        claim.contact = contact;
        claim.reason = reason;
        claim.appearance = appearance;
        claim.color = color;
        claim.brand = brand;
        claim.specialMark = specialMark;
        claim.lostTime = lostTime;
        claim.lostPlace = lostPlace;
        claim.createdAt = System.currentTimeMillis();

// 避免重複點擊送出
        Button btnSubmitClaim =
                findViewById(R.id.btnSubmitClaim);

        btnSubmitClaim.setEnabled(false);
        btnSubmitClaim.setText("處理中...");

// 在背景執行資料庫儲存
        new Thread(() -> {
            try {

                new RemoteRepository(this).submit(claim);

                runOnUiThread(() -> {

                    if (isFinishing() || isDestroyed()) return;

                    new com.google.android.material.dialog.MaterialAlertDialogBuilder(this).setTitle("認領申請已送出")
                        .setMessage("請從首頁的我的認領紀錄查看進度。核對通過後才可安排領取。")
                        .setCancelable(false).setNegativeButton("完成",(d,w)->finish()).setPositiveButton("查看認領進度",(d,w)->{startActivity(new android.content.Intent(this,RecordsActivity.class).putExtra("claims",true));finish();}).show();
                });

            } catch (Exception e) {

                android.util.Log.e(
                        "ClaimActivity",
                        "認領申請儲存失敗",
                        e
                );

                runOnUiThread(() -> {

                    if (isFinishing() || isDestroyed()) return;

                    btnSubmitClaim.setEnabled(true);
                    btnSubmitClaim.setText("送出認領申請");

                    Toast.makeText(
                            ClaimActivity.this,
                            e instanceof IllegalStateException ? e.getMessage() : "申請儲存失敗，請再試一次",
                            Toast.LENGTH_LONG
                    ).show();
                });
            }
        }).start();

    }
}

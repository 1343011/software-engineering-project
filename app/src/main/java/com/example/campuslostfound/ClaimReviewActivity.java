
package com.example.campuslostfound;

import android.content.pm.ApplicationInfo;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class ClaimReviewActivity extends AppCompatActivity {

    private TextView tvReviewItemInfo;
    private TextView tvClaimCount;
    private ImageView imageReviewItem;
    private LinearLayout claimListContainer;

    private int itemId;

    @Override
    protected void onCreate(Bundle savedInstanceState) {

        super.onCreate(savedInstanceState);

        WindowCompat.enableEdgeToEdge(getWindow());
        setContentView(R.layout.activity_claim_review);

        ViewCompat.setOnApplyWindowInsetsListener(
                findViewById(R.id.main), (v, insets) -> {

                    Insets systemBars = insets.getInsets(
                            WindowInsetsCompat.Type.systemBars());

                    v.setPadding(
                            systemBars.left,
                            systemBars.top,
                            systemBars.right,
                            systemBars.bottom);

                    return insets;
                });

        // 綁定介面元件
        tvReviewItemInfo =
                findViewById(R.id.tvReviewItemInfo);

        tvClaimCount =
                findViewById(R.id.tvClaimCount);

        imageReviewItem =
                findViewById(R.id.imageReviewItem);

        claimListContainer =
                findViewById(R.id.claimListContainer);

        Button btnBackReview =
                findViewById(R.id.btnBackReview);

        btnBackReview.setOnClickListener(v -> finish());

        // 尚未完成角色權限，暫時僅供測試版使用
        boolean isDebuggable =
                (getApplicationInfo().flags
                        & ApplicationInfo.FLAG_DEBUGGABLE) != 0;

        if (!isDebuggable) {
            tvReviewItemInfo.setText("尚未開放認領核對功能");
            tvClaimCount.setText("需完成管理者權限驗證");
            return;
        }

        // 接收物品編號
        itemId = getIntent().getIntExtra("itemId", -1);

        if (itemId <= 0) {
            tvReviewItemInfo.setText("尚未選擇物品");
            tvClaimCount.setText("無法讀取認領申請");
            return;
        }

        loadReviewData();
    }

    // 從資料庫讀取原始物品與認領申請
    private void loadReviewData() {

        new Thread(() -> {

            try {

                AppDatabase database =
                        AppDatabase.get(getApplicationContext());

                Item item = database.itemDao()
                        .getById(itemId);

                List<Claim> claims = database.claimDao()
                        .getByItemId(itemId);

                runOnUiThread(() -> {

                    if (isFinishing() || isDestroyed()) return;

                    if (item == null) {
                        tvReviewItemInfo.setText("找不到物品資料");
                        tvClaimCount.setText("無法讀取申請紀錄");
                        return;
                    }

                    showItemInfo(item);
                    showClaimList(claims);
                });

            } catch (Exception e) {

                android.util.Log.e(
                        "ClaimReviewActivity",
                        "資料讀取失敗",
                        e
                );

                runOnUiThread(() -> {

                    if (isFinishing() || isDestroyed()) return;

                    tvReviewItemInfo.setText("資料讀取失敗");
                    tvClaimCount.setText("請返回上一頁後再試一次");
                });
            }

        }).start();
    }

    // 顯示原始物品資料
    private void showItemInfo(Item item) {

        String info =
                "物品編號：" + item.id
                        + "\n物品名稱：" + display(item.name)
                        + "\n物品類別：" + display(item.type)
                        + "\n拾獲時間：" + formatTime(item.timeMillis)
                        + "\n拾獲地點：" + display(item.place)
                        + "\n物品狀態：" + display(item.status);

        tvReviewItemInfo.setText(info);

        if (item.photoPath != null
                && !item.photoPath.isEmpty()) {

            File photoFile = new File(item.photoPath);

            if (photoFile.exists()) {
                imageReviewItem.setImageURI(
                        Uri.fromFile(photoFile));

                imageReviewItem.setVisibility(
                        android.view.View.VISIBLE);
            }
        }
    }

    // 顯示該物品的所有認領申請
    private void showClaimList(List<Claim> claims) {

        claimListContainer.removeAllViews();

        tvClaimCount.setText(
                "共 " + claims.size() + " 筆認領申請");

        if (claims.isEmpty()) {

            TextView emptyView = new TextView(this);

            emptyView.setText("目前尚無認領申請");
            emptyView.setTextSize(16);
            emptyView.setPadding(0, dp(12), 0, dp(12));

            claimListContainer.addView(emptyView);

            return;
        }

        for (Claim claim : claims) {
            addClaimCard(claim);
        }
    }

    // 動態建立每筆認領申請的顯示區塊
    private void addClaimCard(Claim claim) {

        LinearLayout card = new LinearLayout(this);

        card.setOrientation(LinearLayout.VERTICAL);

        card.setPadding(
                dp(16), dp(16), dp(16), dp(16));

        LinearLayout.LayoutParams params =
                new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                );

        params.setMargins(0, 0, 0, dp(16));
        card.setLayoutParams(params);

        GradientDrawable background = new GradientDrawable();

        background.setColor(Color.TRANSPARENT);
        background.setCornerRadius(dp(12));
        background.setStroke(dp(1), Color.GRAY);

        card.setBackground(background);

        TextView title = new TextView(this);

        title.setText("認領申請 #" + claim.id);
        title.setTextSize(18);
        title.setTypeface(null, Typeface.BOLD);

        card.addView(title);

        addField(card, "申請時間",
                formatTime(claim.createdAt));

        addField(card, "聯絡方式",
                claim.contact);

        addField(card, "申請說明",
                claim.reason);

        TextView featureTitle = new TextView(this);

        featureTitle.setText("物品特徵描述");
        featureTitle.setTextSize(18);
        featureTitle.setTypeface(null, Typeface.BOLD);

        featureTitle.setPadding(
                0, dp(16), 0, dp(4));

        card.addView(featureTitle);

        addField(card, "外觀", claim.appearance);
        addField(card, "顏色", claim.color);
        addField(card, "品牌", claim.brand);
        addField(card, "特別標記", claim.specialMark);
        addField(card, "遺失時間", claim.lostTime);
        addField(card, "遺失地點", claim.lostPlace);

        claimListContainer.addView(card);
    }

    // 建立欄位標題及內容
    private void addField(
            LinearLayout parent,
            String label,
            String value) {

        TextView labelView = new TextView(this);

        labelView.setText(label);
        labelView.setTextSize(14);
        labelView.setTypeface(null, Typeface.BOLD);
        labelView.setPadding(0, dp(12), 0, dp(4));

        TextView valueView = new TextView(this);

        valueView.setText(display(value));
        valueView.setTextSize(16);

        parent.addView(labelView);
        parent.addView(valueView);
    }

    // 未填寫的內容統一顯示
    private String display(String value) {

        if (value == null || value.trim().isEmpty()) {
            return "未填寫";
        }

        return value;
    }

    // 將時間戳記轉為可閱讀的日期
    private String formatTime(long timeMillis) {

        SimpleDateFormat formatter =
                new SimpleDateFormat(
                        "yyyy/MM/dd HH:mm",
                        Locale.TAIWAN);

        return formatter.format(new Date(timeMillis));
    }

    // 將 dp 轉換為像素
    private int dp(float value) {

        return Math.round(value *
                getResources()
                        .getDisplayMetrics().density);
    }
}

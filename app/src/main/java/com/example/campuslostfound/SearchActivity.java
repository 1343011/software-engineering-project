
package com.example.campuslostfound;

import android.os.Bundle;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;
import android.content.res.ColorStateList;
import androidx.core.content.ContextCompat;
import android.widget.TextView;
import android.widget.Toast;


import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;

public class SearchActivity extends KeyboardActivity {

    private EditText editKeyword, editSearchPlace;
    private ChipGroup typeChips, timeChips, categories;
    private android.widget.CheckBox includeDone;
    private final ExecutorService photoExecutor=Executors.newFixedThreadPool(2);
    private final android.util.LruCache<String,android.graphics.Bitmap> photos = new android.util.LruCache<String,android.graphics.Bitmap>(8*1024*1024){
        @Override protected int sizeOf(String key,android.graphics.Bitmap value){return value.getByteCount();}
    };
    private ResultAdapter resultsAdapter;
    private TextView tvResultCount;
    private LinearLayout listResults;
    private static final int PAGE_SIZE = 30;
    private int renderedCount;
    private Button moreResults;
    private android.view.View customRangePanel;
    private Button startButton, endButton;
    private long customStart, customEnd;
    private int searchGeneration;
    private boolean lostNotices;
    private java.util.Set<Integer> myItemIds = java.util.Collections.emptySet();

    private final SimpleDateFormat rangeFormat = new SimpleDateFormat("yyyy/MM/dd HH:mm", Locale.TAIWAN);

    private final ExecutorService executor =
            Executors.newSingleThreadExecutor();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        androidx.core.view.WindowCompat.enableEdgeToEdge(getWindow());
        setContentView(R.layout.activity_search);
        android.view.View content = findViewById(android.R.id.content);
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(content, (v, insets) -> {
            androidx.core.graphics.Insets safe = insets.getInsets(
                    androidx.core.view.WindowInsetsCompat.Type.systemBars()
                    | androidx.core.view.WindowInsetsCompat.Type.displayCutout()
                    | androidx.core.view.WindowInsetsCompat.Type.ime());
            v.setPadding(safe.left, safe.top, safe.right, safe.bottom);
            return insets;
        });
        androidx.core.view.ViewCompat.requestApplyInsets(content);
        boolean light = (getResources().getConfiguration().uiMode
                & android.content.res.Configuration.UI_MODE_NIGHT_MASK)
                != android.content.res.Configuration.UI_MODE_NIGHT_YES;
        androidx.core.view.WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView())
                .setAppearanceLightStatusBars(light);
        androidx.core.view.WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView())
                .setAppearanceLightNavigationBars(light);
        findViewById(R.id.searchBack).setOnClickListener(v -> finish());

        listResults = findViewById(R.id.listResults);
        android.view.View header = findViewById(R.id.searchFilterHeader);
        lostNotices=Status.LOST.equals(getIntent().getStringExtra("search_type"));
        ((TextView)header.findViewById(R.id.searchTitle)).setText(lostNotices?"查找失主":"尋找失物");
        ((TextView)header.findViewById(R.id.searchSubtitle)).setText(lostNotices?"查看其他人發布的遺失公告。":getIntent().hasExtra("related_lost_id")?"可能相符的物品優先排列，請核對特徵。":"查看其他人拾獲的物品。");
        android.view.View advanced=header.findViewById(R.id.searchAdvancedPanel);
        header.findViewById(R.id.searchAdvanced).setOnClickListener(v->advanced.setVisibility(advanced.getVisibility()==android.view.View.VISIBLE?android.view.View.GONE:android.view.View.VISIBLE));
        if(savedInstanceState!=null&&savedInstanceState.getBoolean("advanced"))advanced.setVisibility(android.view.View.VISIBLE);
        editSearchPlace=header.findViewById(R.id.editSearchPlace);
        editSearchPlace.setImeHintLocales(android.os.LocaleList.forLanguageTags("zh-TW"));
        editSearchPlace.setOnEditorActionListener((v,a,e)->{if(a==android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH){runSearch();return true;}return false;});
        editKeyword = header.findViewById(R.id.editKeyword);
        editKeyword.setImeHintLocales(android.os.LocaleList.forLanguageTags("zh-TW"));
        typeChips = header.findViewById(R.id.searchTypeChips);
        categories=header.findViewById(R.id.searchCategories);
        includeDone=header.findViewById(R.id.searchIncludeDone);
        includeDone.setText(lostNotices?"顯示已找回公告":"顯示已領回物品");
        CategoryOptions.add(categories,"全部",true);
        for(String c:CategoryOptions.CATEGORIES)CategoryOptions.add(categories,c,true);
        CategoryOptions.choose(categories,"全部");
        ((Button)header.findViewById(R.id.searchPublishLost)).setText(lostNotices?"發布拾獲物品":"找不到物品？發布遺失公告");
        header.findViewById(R.id.searchPublishLost).setOnClickListener(v->{
            android.content.Intent i=new android.content.Intent(this,PublishActivity.class);
            i.putExtra("home_publish_type",lostNotices?Status.FOUND:Status.LOST); startActivity(i);
        });
        timeChips = header.findViewById(R.id.searchTimeChips);
        tvResultCount = header.findViewById(R.id.tvResultCount);
        Button btnSearch = header.findViewById(R.id.btnSearch);
        customRangePanel = header.findViewById(R.id.customRangePanel);
        startButton = header.findViewById(R.id.searchStartTime);
        endButton = header.findViewById(R.id.searchEndTime);
        resultsAdapter = new ResultAdapter(new ArrayList<>());
        
        styleChips(typeChips);
        styleChips(timeChips);
        Calendar now = Calendar.getInstance();
        now.set(Calendar.SECOND, 0);
        now.set(Calendar.MILLISECOND, 0);
        customEnd = now.getTimeInMillis();
        now.add(Calendar.DAY_OF_YEAR, -6);
        now.set(Calendar.HOUR_OF_DAY, 0);
        now.set(Calendar.MINUTE, 0);
        customStart = now.getTimeInMillis();
        if (savedInstanceState != null) {
            CategoryOptions.choose(categories,savedInstanceState.getString("category","全部"));
            includeDone.setChecked(savedInstanceState.getBoolean("include_done"));
            editKeyword.setText(savedInstanceState.getString("searchKeyword", ""));
            editSearchPlace.setText(savedInstanceState.getString("searchPlace",""));
            customStart = savedInstanceState.getLong("customStart", customStart);
            customEnd = savedInstanceState.getLong("customEnd", customEnd);
        }
        refreshRangeLabels();
        startButton.setOnClickListener(v -> pickRangeTime(true));
        endButton.setOnClickListener(v -> pickRangeTime(false));

        typeChips.check(lostNotices?R.id.searchTypeLost:R.id.searchTypeFound);
        timeChips.check(savedInstanceState == null ? R.id.searchTimeAny
                : savedInstanceState.getInt("timeChip", R.id.searchTimeAny));
        updateRangeVisibility();
        findViewById(R.id.searchRoot).requestFocus();
        typeChips.setOnCheckedStateChangeListener((group, checkedIds) -> runSearch());
        timeChips.setOnCheckedStateChangeListener((group, checkedIds) -> {
            updateRangeVisibility();
            runSearch();
        });

        categories.setOnCheckedStateChangeListener((g,ids)->runSearch());
        includeDone.setOnCheckedChangeListener((v,c)->runSearch());
        btnSearch.setOnClickListener(v -> runSearch());
        header.findViewById(R.id.searchReset).setOnClickListener(v->{editKeyword.setText("");editSearchPlace.setText("");CategoryOptions.choose(categories,"全部");includeDone.setChecked(false);timeChips.check(R.id.searchTimeAny);runSearch();});
        tvResultCount.setOnClickListener(v->runSearch());
        editKeyword.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH) {
                runSearch();
                return true;
            }
            return false;
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        searchItems();
    }

    private void styleChips(ChipGroup group) {
        int[][] states = { {android.R.attr.state_checked}, {} };
        int green = ContextCompat.getColor(this, R.color.home_green);
        int white = ContextCompat.getColor(this, R.color.home_on_green);
        int surface = ContextCompat.getColor(this, R.color.home_surface);
        int ink = ContextCompat.getColor(this, R.color.home_ink);
        for (int i = 0; i < group.getChildCount(); i++) {
            Chip chip = (Chip) group.getChildAt(i);
            chip.setChipBackgroundColor(new ColorStateList(states, new int[] {green, surface}));
            chip.setTextColor(new ColorStateList(states, new int[] {white, ink}));
            chip.setCheckedIconTint(ColorStateList.valueOf(white));
            chip.setEnsureMinTouchTargetSize(true);
        }
    }

    private void updateRangeVisibility() {
        customRangePanel.setVisibility(timeChips.getCheckedChipId() == R.id.searchTimeCustom
                ? android.view.View.VISIBLE : android.view.View.GONE);
    }

    private void updateResults(List<Item> items) {
        photos.evictAll();
        resultsAdapter.setNotifyOnChange(false);
        resultsAdapter.clear();
        resultsAdapter.addAll(items);
        listResults.removeAllViews();
        renderedCount = 0;
        appendResults();
    }

    // Keep the input outside recycled list rows; cap the number of views per page.
    private void appendResults() {
        if (moreResults != null) listResults.removeView(moreResults);
        int count = Math.min(resultsAdapter.getCount(), renderedCount + PAGE_SIZE);
        int gap = (int) (10 * getResources().getDisplayMetrics().density);
        while (renderedCount < count) {
            android.view.View card = resultsAdapter.getView(renderedCount++, null, listResults);
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            params.bottomMargin = gap;
            listResults.addView(card, params);
        }
        if (renderedCount < resultsAdapter.getCount()) {
            moreResults = new com.google.android.material.button.MaterialButton(this);
            moreResults.setText("顯示更多物品");
            moreResults.setOnClickListener(v -> appendResults());
            listResults.addView(moreResults, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        } else {
            moreResults = null;
        }
    }

    private void hideSearchKeyboard() {
        dismissPageKeyboard();
    }

    private void runSearch() {
        hideSearchKeyboard();
        searchItems();
    }

    private void refreshRangeLabels() {
        startButton.setText(rangeFormat.format(new Date(customStart)).replace(" ", "\n"));
        endButton.setText(rangeFormat.format(new Date(customEnd)).replace(" ", "\n"));
        startButton.setContentDescription("開始時間：" + rangeFormat.format(new Date(customStart)) + "，點擊修改");
        endButton.setContentDescription("結束時間：" + rangeFormat.format(new Date(customEnd)) + "，點擊修改");
    }

    private void pickRangeTime(boolean start) {
        hideSearchKeyboard();
        Calendar initial = Calendar.getInstance();
        initial.setTimeInMillis(start ? customStart : customEnd);
        android.app.DatePickerDialog dateDialog = new android.app.DatePickerDialog(
                this, (picker, year, month, day) -> {
            new android.app.TimePickerDialog(this, (timePicker, hour, minute) -> {
                Calendar selected = Calendar.getInstance();
                selected.clear();
                selected.set(year, month, day, hour, minute, 0);
                if (start) customStart = selected.getTimeInMillis();
                else customEnd = selected.getTimeInMillis();
                refreshRangeLabels();
                searchItems();
            }, initial.get(Calendar.HOUR_OF_DAY), initial.get(Calendar.MINUTE), true).show();
        }, initial.get(Calendar.YEAR), initial.get(Calendar.MONTH), initial.get(Calendar.DAY_OF_MONTH));
        dateDialog.getDatePicker().setMaxDate(System.currentTimeMillis());
        dateDialog.show();
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        outState.putBoolean("advanced",findViewById(R.id.searchAdvancedPanel).getVisibility()==android.view.View.VISIBLE);
        outState.putString("category",CategoryOptions.selected(categories));
        outState.putBoolean("include_done",includeDone.isChecked());
        outState.putString("searchKeyword", editKeyword.getText().toString());
        outState.putString("searchPlace",editSearchPlace.getText().toString());
        outState.putLong("customStart", customStart);
        outState.putLong("customEnd", customEnd);
        outState.putInt("typeChip", typeChips.getCheckedChipId());
        outState.putInt("timeChip", timeChips.getCheckedChipId());
        super.onSaveInstanceState(outState);
    }

    private void searchItems() {

        final int generation = ++searchGeneration;
        String keyword = editKeyword.getText()
                .toString().trim().toLowerCase(Locale.ROOT);

        String locationFilter=editSearchPlace.getText().toString().trim().toLowerCase(Locale.ROOT);
        int selectedType = typeChips.getCheckedChipId();
        String type = selectedType == R.id.searchTypeLost ? Status.LOST
                : selectedType == R.id.searchTypeFound ? Status.FOUND : "全部";
        int time = timeChips.getCheckedChipId();
        String category=CategoryOptions.selected(categories);
        boolean showDone=includeDone.isChecked();

        Calendar calendar = Calendar.getInstance();

        calendar.set(Calendar.HOUR_OF_DAY, 0);
        calendar.set(Calendar.MINUTE, 0);
        calendar.set(Calendar.SECOND, 0);
        calendar.set(Calendar.MILLISECOND, 0);

        if (time == R.id.searchTimeWeek) {
            calendar.add(Calendar.DAY_OF_YEAR, -6);
        } else if (time == R.id.searchTimeMonth) {
            calendar.add(Calendar.DAY_OF_YEAR, -29);
        }

        boolean custom = time == R.id.searchTimeCustom;
        if (custom && customStart > customEnd) {
            updateResults(java.util.Collections.emptyList());
            tvResultCount.setText("開始時間不能晚於結束時間");
            Toast.makeText(this, "請確認自訂時間範圍", Toast.LENGTH_SHORT).show();
            return;
        }
        long startTime = custom ? customStart : time == R.id.searchTimeAny
                ? Long.MIN_VALUE : calendar.getTimeInMillis();
        // Include the entire selected ending minute (e.g. 12:30:00–12:30:59).
        long endTime = custom ? customEnd + 59_999L : System.currentTimeMillis();

        executor.execute(() -> {
            try {

                // 兩個請求同時送出，減少等待時間。
                java.util.concurrent.FutureTask<List<Item>> ownItems =
                        new java.util.concurrent.FutureTask<>(() -> new RemoteRepository(this).items("/my/items"));
                new Thread(ownItems).start();
                List<Item> items = new RemoteRepository(this).items("/items");

                ArrayList<Item> results = new ArrayList<>();

                // 記下自己發布的物品，詳情頁不提供認領。讀取失敗時仍由伺服器擋下。
                java.util.Set<Integer> mine = new java.util.HashSet<>();
                try { for (Item own : ownItems.get()) mine.add(own.id); }
                catch (Exception ignored) { }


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
                            time == R.id.searchTimeAny
                                    || (item.timeMillis >= startTime
                                    && item.timeMillis <= endTime);

                    boolean categoryMatch=category==null||"全部".equals(category)||category.equals(item.category)||("其他".equals(category)&&item.category==null);
                    if (keywordMatch && place.toLowerCase(Locale.ROOT).contains(locationFilter) && typeMatch && timeMatch && categoryMatch && (showDone||!Status.DONE.equals(item.status))) {

                        results.add(item);
                    }
                }

                results.sort((a,b)->{int state=Boolean.compare(!Status.WAIT.equals(a.status),!Status.WAIT.equals(b.status));return state!=0?state:Integer.compare(matchScore(b),matchScore(a));});
                runOnUiThread(() -> {

                    if (isFinishing() || isDestroyed() || generation != searchGeneration) return;

                    myItemIds = mine;
                    updateResults(results);

                    tvResultCount.setText(
                            "搜尋結果：" + results.size() + " 筆");

                    if (results.isEmpty()) {
                        tvResultCount.setText("找不到符合條件的物品");
                    }
                });

            } catch (Exception e) {
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed() || generation != searchGeneration) return;

                    updateResults(java.util.Collections.emptyList());
                    tvResultCount.setText("讀取失敗，點此重試");

                    Toast.makeText(this,
                            "無法讀取物品資料",
                            Toast.LENGTH_SHORT).show();
                });
            }
        });
    }

    private class ResultAdapter extends ArrayAdapter<Item> {
        private final SimpleDateFormat formatter = new SimpleDateFormat("yyyy/MM/dd HH:mm", Locale.TAIWAN);
        ResultAdapter(List<Item> items) {
            super(SearchActivity.this, 0, items);
        }

        @Override
        public android.view.View getView(int position, android.view.View convertView, android.view.ViewGroup parent) {
            android.view.View view = convertView;
            if (view == null) view = getLayoutInflater().inflate(R.layout.item_search_card, parent, false);
            Item item = getItem(position);
            if (item == null) return view;
            ((TextView) view.findViewById(R.id.searchItemName)).setText(item.name == null ? "" : item.name);
            ((TextView) view.findViewById(R.id.searchItemType)).setText((item.type == null ? "" : item.type) + " · " + (item.category==null?"未分類":item.category));
            ((TextView) view.findViewById(R.id.searchItemPlace)).setText("地點：" + (item.place == null ? "" : item.place));
            ((TextView) view.findViewById(R.id.searchItemTime)).setText("時間：" + formatter.format(new Date(item.timeMillis)));
            TextView status = view.findViewById(R.id.searchItemStatus);
            boolean done = Status.DONE.equals(item.status);
            status.setText(Status.display(item));
            status.setBackgroundResource(done ? R.drawable.ui_badge_done : R.drawable.ui_badge_pending);
            status.setTextColor(androidx.core.content.ContextCompat.getColor(SearchActivity.this,
                    done ? R.color.manage_done_ink : R.color.manage_pending_ink));
            if(Status.REVIEW.equals(item.status)||Status.READY.equals(item.status)){
                boolean ready=Status.READY.equals(item.status);
                android.graphics.drawable.GradientDrawable badge=new android.graphics.drawable.GradientDrawable();
                badge.setCornerRadius(100f);badge.setColor(ContextCompat.getColor(SearchActivity.this,ready?R.color.manage_ready_bg:R.color.manage_review_bg));
                status.setBackground(badge);status.setTextColor(ContextCompat.getColor(SearchActivity.this,ready?R.color.manage_ready_ink:R.color.manage_review_ink));
            }
            android.widget.ImageView image=view.findViewById(R.id.searchItemPhoto);
            loadPhoto(item.photoPath,image,320);
            view.findViewById(R.id.searchDetail).setOnClickListener(v->showDetail(item));
            view.setOnClickListener(v->showDetail(item));
            return view;
        }
    }

    private int matchScore(Item i){
        if(!getIntent().hasExtra("related_lost_id"))return 0;
        int n=0;String name=getIntent().getStringExtra("match_name"),category=getIntent().getStringExtra("match_category"),place=getIntent().getStringExtra("match_place");
        if(name!=null&&i.name!=null&&(i.name.contains(name)||name.contains(i.name)))n+=5;
        if(category!=null&&category.equals(i.category))n+=3;
        if(place!=null&&i.place!=null&&(i.place.contains(place)||place.contains(i.place)))n+=2;
        if(Math.abs(i.timeMillis-getIntent().getLongExtra("match_time",0))<7L*86400000)n++;
        return n;
    }
    private void showDetail(Item i){
        android.widget.LinearLayout panel=new android.widget.LinearLayout(this);
        panel.setOrientation(android.widget.LinearLayout.VERTICAL);
        int dp=(int)(24*getResources().getDisplayMetrics().density);panel.setPadding(dp,0,dp,0);
        android.widget.ImageView photo=new android.widget.ImageView(this);
        photo.setLayoutParams(new android.widget.LinearLayout.LayoutParams(-1,(int)(180*getResources().getDisplayMetrics().density)));
        photo.setScaleType(android.widget.ImageView.ScaleType.FIT_CENTER);panel.addView(photo);loadPhoto(i.photoPath,photo,640);
        android.widget.TextView details=new android.widget.TextView(this);details.setTextSize(16);
        details.setText("物品類別："+(i.category==null?"未分類":i.category)+"\n地點："+i.place+"\n時間："+rangeFormat.format(new Date(i.timeMillis))+"\n狀態："+Status.display(i)
                +(myItemIds.contains(i.id)?"\n這是你發布的公告":Status.FOUND.equals(i.type)?"\n核對通過後可在我的認領紀錄查看領取方式":""));panel.addView(details);
        com.google.android.material.dialog.MaterialAlertDialogBuilder dialog=new com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                .setTitle(i.name).setView(panel).setNegativeButton("關閉",null);
        boolean own=myItemIds.contains(i.id);
        if(!own&&Status.accepting(i))dialog.setPositiveButton("申請認領",(d,w)->{
            android.content.Intent intent=new android.content.Intent(this,ClaimActivity.class);
            intent.putExtra("itemId",i.id);intent.putExtra("itemName",i.name);intent.putExtra("related_lost_id",getIntent().getIntExtra("related_lost_id",0));intent.putExtra("related_lost_label",getIntent().getStringExtra("match_name")+" · "+getIntent().getStringExtra("match_place"));startActivity(intent);
        });
        else if(!own&&Status.LOST.equals(i.type)&&!Status.DONE.equals(i.status))dialog.setPositiveButton("我可能撿到了這件物品",(d,w)->{android.content.Intent intent=new android.content.Intent(this,PublishActivity.class);intent.putExtra("home_publish_type",Status.FOUND);intent.putExtra("suggested_name",i.name);intent.putExtra("suggested_category",i.category);intent.putExtra("source_lost_id",i.id);startActivity(intent);});
        dialog.show();
    }

    private void loadPhoto(String path,android.widget.ImageView image,int size){
        image.setImageDrawable(null); image.setVisibility(android.view.View.GONE);
        String key=path==null?null:path+"#"+size;
        image.setTag(key); if(key==null)return;
        android.graphics.Bitmap cached=photos.get(key);
        if(cached!=null){image.setImageBitmap(cached);image.setVisibility(android.view.View.VISIBLE);return;}
        if(photoExecutor.isShutdown())return;
        photoExecutor.execute(()->{
            try{
                android.graphics.Bitmap bitmap=RemoteRepository.photo(path,size);
                if(bitmap==null)return;photos.put(key,bitmap);
                runOnUiThread(()->{if(!isDestroyed()&&key.equals(image.getTag())){image.setImageBitmap(bitmap);image.setVisibility(android.view.View.VISIBLE);}});
            }catch(Exception ignored){}
        });
    }

    @Override
    protected void onDestroy() {
        executor.shutdownNow();photoExecutor.shutdownNow();photos.evictAll();
        super.onDestroy();
    }
}

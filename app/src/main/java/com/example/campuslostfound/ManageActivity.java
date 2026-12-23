package com.example.campuslostfound;

import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.inputmethod.EditorInfo;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodManager;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import android.util.LruCache;

import androidx.activity.OnBackPressedCallback;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.chip.Chip;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.textfield.TextInputEditText;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class ManageActivity extends KeyboardActivity {

    private static final String PENDING = "待認領";
    private static final String READY = "待領取";
    private static final String REVIEW = "審核中";
    private static final String DONE = "已領回";

    private final ExecutorService databaseExecutor = Executors.newSingleThreadExecutor();
    private final ExecutorService photoExecutor = Executors.newFixedThreadPool(2);
    private final LruCache<String, Bitmap> photoCache = new LruCache<String, Bitmap>(8 * 1024 * 1024) {
        @Override protected int sizeOf(String key, Bitmap value) { return value.getByteCount(); }
    };
    private final ArrayList<Item> allItems = new ArrayList<>();
    private final ArrayList<Item> visibleItems = new ArrayList<>();
    private final SimpleDateFormat formatter =
            new SimpleDateFormat("yyyy/MM/dd HH:mm", Locale.TAIWAN);

    private RemoteRepository database;
    private View listPanel, emptyPanel;
    private ScrollView editPanel;
    private TextView header, pendingCount, reviewCount, readyCount, doneCount, itemCount, emptyText, editMeta,
            editNoPhoto, statusNote;
    private ListView listView;
    private ChipGroup filter;
    private TextInputEditText searchInput;
    private TextView detailName, detailPlace;
    private View editPhotoCard;
    private ImageView editPhoto;
    private MaterialButton cancelButton, retryButton;
    private ItemAdapter adapter;
    private Item editingItem;
    private boolean saving, loading, loadFailed, loaded, oldestFirst;
    private MaterialButton sortButton, actionButton, pendingRequests;
    private final java.util.HashMap<Integer,Integer> requestCounts = new java.util.HashMap<>();
    private boolean onlyRequests;
    private Bundle pendingRestore;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (!AdminGate.authorized()) { finish(); return; }
        WindowCompat.enableEdgeToEdge(getWindow());
        setContentView(R.layout.activity_manage);
        boolean light = (getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK) != Configuration.UI_MODE_NIGHT_YES;
        WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView())
                .setAppearanceLightStatusBars(light);
        WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView())
                .setAppearanceLightNavigationBars(light);
        View root = findViewById(R.id.manageRoot);
        ViewCompat.setOnApplyWindowInsetsListener(root, (v, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars()
                    | WindowInsetsCompat.Type.displayCutout()
                    | WindowInsetsCompat.Type.ime());
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return insets;
        });
        ViewCompat.requestApplyInsets(root);

        database = new RemoteRepository(this);
        listPanel = findViewById(R.id.manageListPanel);
        editPanel = findViewById(R.id.manageEditPanel);
        header = findViewById(R.id.manageHeader);
        pendingCount = findViewById(R.id.managePendingCount);
        readyCount = findViewById(R.id.manageReadyCount);
        reviewCount = findViewById(R.id.manageReviewCount);
        doneCount = findViewById(R.id.manageDoneCount);
        itemCount = findViewById(R.id.tvItemCount);
        emptyPanel = findViewById(R.id.manageEmptyPanel);
        emptyText = findViewById(R.id.tvEmptyItems);
        retryButton = findViewById(R.id.manageRetry);
        listView = findViewById(R.id.listManageItems);
        filter = findViewById(R.id.manageFilter);
        searchInput = findViewById(R.id.manageSearchInput);
        searchInput.setImeHintLocales(android.os.LocaleList.forLanguageTags("zh-TW"));
        editPhotoCard = findViewById(R.id.manageEditPhotoCard);
        editMeta = findViewById(R.id.manageEditMeta);
        editPhoto = findViewById(R.id.manageEditPhoto);
        editNoPhoto = findViewById(R.id.manageEditNoPhoto);
        detailName = findViewById(R.id.manageDetailName);
        detailPlace = findViewById(R.id.manageDetailPlace);
        statusNote = findViewById(R.id.manageStatusNote);
        cancelButton = findViewById(R.id.manageCancel);

        actionButton = findViewById(R.id.manageAction);
        pendingRequests = findViewById(R.id.managePendingRequests);
        pendingRequests.setOnClickListener(v -> {
            boolean next = !onlyRequests;
            filter.check(R.id.manageFilterAll);
            onlyRequests = next;
            renderList();
        });
        actionButton.setOnClickListener(v -> {
            if (editingItem == null) return;
            Item i = editingItem;
            if (DONE.equals(i.status)) {
                new MaterialAlertDialogBuilder(this).setTitle(DONE.equals(i.status) ? "更正已領回狀態？" : "取消領取安排？")
                    .setMessage("物品將回到待認領或審核中，原申請及歷程保留。")
                    .setNegativeButton("取消",null).setPositiveButton("確認",(d,w)->reasonDialog("重新開放原因",reason->database.reopen(i.id,i.status,reason))).show();
            } else confirmQuickReturn(i);
        });
        findViewById(R.id.manageCancelPickup).setOnClickListener(v -> {
            if (editingItem == null || !READY.equals(editingItem.status)) return;
            Item i=editingItem;
            new MaterialAlertDialogBuilder(this).setTitle("取消領取安排？")
                .setMessage("已通過的申請將結案；其他待審核申請保留。")
                .setNegativeButton("取消",null).setPositiveButton("確認",(d,w)->reasonDialog("取消領取原因",reason->database.reopen(i.id,i.status,reason))).show();
        });
        findViewById(R.id.manageReadyCard).setOnClickListener(v -> toggleFilter(R.id.manageFilterReady));
        sortButton = findViewById(R.id.manageSort);
        sortButton.setOnClickListener(v -> {
            oldestFirst = !oldestFirst;
            updateSortLabel();
            renderList();
        });
        findViewById(R.id.managePendingCard).setOnClickListener(v -> toggleFilter(R.id.manageFilterPending));
        findViewById(R.id.manageReviewCard).setOnClickListener(v -> toggleFilter(R.id.manageFilterReview));
        findViewById(R.id.manageDoneCard).setOnClickListener(v -> toggleFilter(R.id.manageFilterDone));
        findViewById(R.id.manageWithdraw).setOnClickListener(v -> {
            if(editingItem==null||saving)return;
            Item i=editingItem;
            new MaterialAlertDialogBuilder(this).setTitle("下架這則公告？")
                .setMessage("公告及照片將不再公開，未完成的認領申請將結案。資料與更新歷程仍會保留。")
                .setNegativeButton("取消",null).setPositiveButton("繼續",(d,w)->reasonDialog("下架原因",reason->database.withdraw(i.id,i.status,reason))).show();
        });
        findViewById(R.id.manageHistory).setOnClickListener(v -> showHistory());
        findViewById(R.id.manageClaims).setOnClickListener(v -> showClaims());
        styleFilterControls();
        adapter = new ItemAdapter();
        listView.setAdapter(adapter);
        listView.setOnItemClickListener((parent, view, position, id) -> {
            if (position < visibleItems.size()) openEditor(visibleItems.get(position));
        });
        findViewById(R.id.btnManageBack).setOnClickListener(v -> navigateBack());
        cancelButton.setOnClickListener(v -> navigateBack());
        retryButton.setOnClickListener(v -> loadItems());
        itemCount.setOnClickListener(v -> loadItems());
        filter.setOnCheckedStateChangeListener((group, checkedIds) -> { onlyRequests = false; renderList(); });
        searchInput.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence text, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence text, int start, int before, int count) {
                renderList();
            }
            @Override public void afterTextChanged(Editable text) {}
        });
        searchInput.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                hideKeyboard();
                return true;
            }
            return false;
        });

        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override public void handleOnBackPressed() { navigateBack(); }
        });
        if (savedInstanceState != null) {
            oldestFirst = savedInstanceState.getBoolean("oldest_first");
            onlyRequests = savedInstanceState.getBoolean("only_requests");
            updateSortLabel();
            filter.check(savedInstanceState.getInt("manage_filter", R.id.manageFilterAll));
            searchInput.setText(savedInstanceState.getString("manage_query", ""));
            if (savedInstanceState.containsKey("edit_id")) pendingRestore = savedInstanceState;
        }
    }

    @Override protected void onResume() {
        super.onResume();
        if (!AdminGate.authorized()) { finish(); return; }
        loadItems();
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putBoolean("only_requests", onlyRequests);
        out.putBoolean("oldest_first", oldestFirst);
        out.putInt("manage_filter", filter.getCheckedChipId());
        out.putString("manage_query", input(searchInput));
        if (editingItem != null && !saving) {
            out.putInt("edit_id", editingItem.id);
        } else if (pendingRestore != null) {
            out.putInt("edit_id", pendingRestore.getInt("edit_id")); // 尚未載完又旋轉
        }
    }

    private boolean active() { return !isFinishing() && !isDestroyed(); }

    private long lastRefresh;
    private void loadItems() {
        if (loading || !active()) return;
        loading = true;
        loadFailed = false;
        renderList();
        databaseExecutor.execute(() -> {
            try {
                List<Item> result = database.items("/admin/items");
                java.util.HashMap<Integer,Integer> counts = new java.util.HashMap<>();
                for (Claim c : database.claims("/admin/claims")) {
                    if (Workflow.REQUEST.equals(Workflow.claimState(c)))
                        counts.put(c.itemId,counts.getOrDefault(c.itemId,0)+1);
                }
                runOnUiThread(() -> {
                    if (!active()) return;
                    loading = false;
                    loaded = true;
                    lastRefresh=System.currentTimeMillis();
                    allItems.clear();
                    allItems.addAll(result);
                    requestCounts.clear(); requestCounts.putAll(counts);
                    renderList();
                    restoreEditor();
                    refreshEditor();
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    if (!active()) return;
                    loading = false;
                    loadFailed = true;
                    renderList();
                    Toast.makeText(this, "讀取資料失敗，請重新載入", Toast.LENGTH_SHORT).show();
                });
            }
        });
    }

    private void restoreEditor() {
        if (pendingRestore == null || editingItem != null) return;
        Bundle state = pendingRestore;
        pendingRestore = null;
        int id = state.getInt("edit_id");
        for (Item item : allItems) {
            if (item.id == id) {
                openEditor(item);
                return;
            }
        }
    }

    /** 詳情頁開啟時若資料已被他人變更，換成最新內容，避免持續用過時狀態操作。 */
    private void refreshEditor() {
        if (editingItem == null || saving) return;
        for (Item item : allItems) {
            if (item.id != editingItem.id) continue;
            if (!java.util.Objects.equals(item.status, editingItem.status)
                    || !java.util.Objects.equals(item.name, editingItem.name)
                    || !java.util.Objects.equals(item.place, editingItem.place)) openEditor(item);
            return;
        }
    }

    private void toggleFilter(int id) {
        hideKeyboard();
        onlyRequests = false;
        filter.check(filter.getCheckedChipId() == id ? R.id.manageFilterAll : id);
    }

    private void updateSortLabel() {
        sortButton.setText(oldestFirst ? "待審核優先 · 最舊" : "待審核優先 · 最新");
    }

    private void renderList() {
        if (filter == null) return;
        int waiting = 0, reviewing = 0, ready = 0, returned = 0, requests = 0;
        visibleItems.clear();
        int selection = filter.getCheckedChipId();
        String query = input(searchInput).trim().toLowerCase(Locale.ROOT);
        for (Item item : allItems) {
            if (PENDING.equals(item.status)) waiting++;
            if (DONE.equals(item.status)) returned++;
            if (REVIEW.equals(item.status)) reviewing++;
            if (READY.equals(item.status)) ready++;
            int count = Workflow.accepting(item) ? requestCounts.getOrDefault(item.id,0) : 0;
            requests += count;
            if (onlyRequests && count == 0) continue;
            if (selection == R.id.manageFilterReady && !READY.equals(item.status)) continue;
            if (selection == R.id.manageFilterPending && !PENDING.equals(item.status)) continue;
            if (selection == R.id.manageFilterReview && !REVIEW.equals(item.status)) continue;
            if (selection == R.id.manageFilterDone && !DONE.equals(item.status)) continue;
            if (!query.isEmpty() && !value(item.name).toLowerCase(Locale.ROOT).contains(query)
                    && !value(item.place).toLowerCase(Locale.ROOT).contains(query)
                    && !String.valueOf(item.id).contains(query)) continue;
            visibleItems.add(item);
        }
        visibleItems.sort((a,b) -> {
            int priority=Boolean.compare(!REVIEW.equals(a.status),!REVIEW.equals(b.status));if(priority!=0)return priority;
            int comparison = Long.compare(a.timeMillis,b.timeMillis);
            if (comparison == 0) comparison = Integer.compare(a.id,b.id);
            return oldestFirst ? comparison : -comparison;
        });
        readyCount.setText(loaded ? String.valueOf(ready) : "—");
        pendingRequests.setText((onlyRequests ? "清除篩選 · " : "查看待處理申請 · ") + requests + " 筆");
        reviewCount.setText(loaded ? String.valueOf(reviewing) : "—");
        pendingCount.setText(loaded ? String.valueOf(waiting) : "—");
        doneCount.setText(loaded ? String.valueOf(returned) : "—");
        itemCount.setText(loaded ? "顯示 " + visibleItems.size() + " 筆／共 "
                + allItems.size() + " 筆 · 更新 "+new java.text.SimpleDateFormat("HH:mm",Locale.TAIWAN).format(new Date(lastRefresh))+" · 點此更新" : "正在讀取物品");
        adapter.notifyDataSetChanged();
        boolean empty = visibleItems.isEmpty();
        listView.setVisibility(empty ? View.GONE : View.VISIBLE);
        emptyPanel.setVisibility(empty ? View.VISIBLE : View.GONE);
        retryButton.setVisibility(loadFailed ? View.VISIBLE : View.GONE);
        if (loadFailed && loaded) itemCount.setText("重新整理失敗，顯示上次資料");
        if (loadFailed) emptyText.setText("無法讀取物品資料");
        else if (loading && !loaded) emptyText.setText("正在載入資料…");
        else if (allItems.isEmpty()) emptyText.setText("目前沒有物品\n請先發布一筆失物資訊");
        else emptyText.setText("沒有符合篩選條件的物品");
    }

    private void openEditor(Item item) {
        if (saving) return;
        hideKeyboard();
        editingItem = item;
        header.setText("物品資料管理");
        detailName.setText(value(item.name));
        detailPlace.setText("發生地點："+value(item.place));
        editMeta.setText("物品編號 #" + item.id + "  ·  " + value(item.type)
                + "\n時間：" + formatter.format(new Date(item.timeMillis)) + "\n類別：" + (item.category==null?"未分類":item.category)
                + (item.sourceLostId>0?"\n可能關聯遺失公告 #"+item.sourceLostId:"") + (item.closedByFoundId>0?"\n由拾獲物品 #"+item.closedByFoundId+" 結案":"")
                + (item.custody==null?"":"\n保管方式："+item.custody) + (item.publisherContact==null?"":"\n刊登者聯絡："+item.publisherContact));
        renderStatusNote();
        actionButton.setVisibility((PENDING.equals(item.status)||READY.equals(item.status)||DONE.equals(item.status))?View.VISIBLE:View.GONE);
        MaterialButton claimsButton=findViewById(R.id.manageClaims);
        claimsButton.setVisibility("拾獲".equals(item.type)?View.VISIBLE:View.GONE);
        claimsButton.setText(REVIEW.equals(item.status)?"認領申請（查看與審核）":"查看認領紀錄");
        actionButton.setText(DONE.equals(item.status) ? "更正已領回狀態" : "確認實際交還");
        findViewById(R.id.manageWithdraw).setVisibility((PENDING.equals(item.status)||REVIEW.equals(item.status)||READY.equals(item.status))?View.VISIBLE:View.GONE);
        findViewById(R.id.manageCancelPickup).setVisibility(READY.equals(item.status)?View.VISIBLE:View.GONE);
        boolean hasPhoto = item.photoPath != null && !item.photoPath.isEmpty();
        ViewGroup.LayoutParams photoParams = editPhotoCard.getLayoutParams();
        photoParams.height = dp(hasPhoto ? 160 : 52);
        editPhotoCard.setLayoutParams(photoParams);
        loadPhoto(item.photoPath, editPhoto, editNoPhoto, 640);
        listPanel.setVisibility(View.GONE);
        editPanel.setVisibility(View.VISIBLE);
        editPanel.scrollTo(0, 0);
        editPanel.setFocusableInTouchMode(true);
        editPanel.requestFocus();
    }

    private void renderStatusNote() {
        if (editingItem == null) return;
        statusNote.setText("目前狀態：" + value(editingItem.status)
                + "\n請透過認領審核或交還操作更新狀態。");
    }

    // 直接從管理清單更新狀態，不寫入名稱或地點。
    private void confirmQuickReturn(Item item) {
        if (saving || !(PENDING.equals(item.status) || READY.equals(item.status))) return;
        hideKeyboard();
        if (PENDING.equals(item.status) && "拾獲".equals(item.type)) { directReturnDialog(item); return; }
        new MaterialAlertDialogBuilder(this).setTitle("確認實際交還")
                .setMessage("「" + value(item.name) + "」已交還給失主？此操作將結案其他尚未處理的申請。")
                .setNegativeButton("取消",null)
                .setPositiveButton("確認已領回", (d, w) ->
                        performWorkflow(() ->
                                database.returned(item.id, item.status, "", "確認物品已交還")
                        )
                ).show();
    }

    /** 沒有已核准的申請時，須留下領取人與核對說明。 */
    private void directReturnDialog(Item item) {
        android.widget.LinearLayout panel = new android.widget.LinearLayout(this);
        panel.setOrientation(android.widget.LinearLayout.VERTICAL);
        panel.setPadding(dp(24), 0, dp(24), 0);
        EditText recipient = new EditText(this);
        recipient.setHint("領取人（必填）");
        recipient.setSingleLine();
        panel.addView(recipient);
        EditText note = new EditText(this);
        note.setHint("如何核對身分與物品（必填）");
        panel.addView(note);
        androidx.appcompat.app.AlertDialog d = new MaterialAlertDialogBuilder(this).setTitle("確認實際交還")
                .setMessage("「" + value(item.name) + "」沒有已核准的認領申請，請記錄領取人與核對方式。內容僅供管理者查閱。")
                .setView(panel).setNegativeButton("取消", null).setPositiveButton("確認已領回", null).create();
        d.setOnShowListener(x -> d.getButton(-1).setOnClickListener(v -> {
            String who = recipient.getText().toString().trim(), how = note.getText().toString().trim();
            if (who.isEmpty()) { recipient.setError("請填寫領取人"); recipient.requestFocus(); return; }
            if (how.isEmpty()) { note.setError("請填寫核對說明"); note.requestFocus(); return; }
            d.dismiss();
            performWorkflow(() -> database.returned(item.id, item.status, who, how));
        }));
        d.show();
    }

    private void reasonDialog(String title,java.util.function.Consumer<String> action){
        EditText reason=new EditText(this);reason.setHint("請填寫原因或處理說明");
        androidx.appcompat.app.AlertDialog d=new MaterialAlertDialogBuilder(this).setTitle(title).setView(reason).setNegativeButton("取消",null).setPositiveButton("確認",null).create();
        d.setOnShowListener(v->d.getButton(-1).setOnClickListener(btn->{String text=reason.getText().toString().trim();if(text.isEmpty()){reason.setError("請填寫說明");return;}d.dismiss();performWorkflow(()->action.accept(text));}));d.show();
    }
    private void performWorkflow(Runnable operation) {
        if (saving || !active() || !AdminGate.authorized()) return;
        setSaving(true);
        hideKeyboard();
        databaseExecutor.execute(() -> {
            try {
                operation.run();
                runOnUiThread(() -> {
                    if (!active()) return;
                    setSaving(false);
                    Toast.makeText(this,"狀態已更新",Toast.LENGTH_SHORT).show();
                    showList();
                    loadItems();
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    if (!active()) return;
                    setSaving(false);
                    Toast.makeText(this,e instanceof IllegalStateException ? e.getMessage() : "更新失敗，請重試",Toast.LENGTH_LONG).show();
                    loadItems();
                });
            }
        });
    }

    private void showHistory() {
        if (editingItem == null || saving) return;
        int id = editingItem.id;
        hideKeyboard();
        databaseExecutor.execute(() -> {
            try {
                List<ItemHistory> history = database.history(id);
                runOnUiThread(() -> {
                    if (!active() || editingItem == null || editingItem.id != id) return;
                    String[] rows = new String[history.size()];
                    for (int i = 0; i < history.size(); i++) {
                        ItemHistory h = history.get(i);
                        StringBuilder text = new StringBuilder(h.action).append("\n")
                                .append(formatter.format(new Date(h.changedAt)));
                        if ("建立物品".equals(h.action)) {
                            text.append("\n").append(value(h.newName)).append(" · ").append(value(h.newPlace))
                                    .append("\n狀態：").append(value(h.newStatus));
                        } else {
                            appendChange(text, "名稱", h.oldName, h.newName);
                            appendChange(text, "地點", h.oldPlace, h.newPlace);
                            appendChange(text, "狀態", h.oldStatus, h.newStatus);
                        }
                        rows[i] = text.toString()+(h.actor==null?"":"\n處理者："+h.actor)+(h.reason==null||h.reason.isEmpty()?"":"\n說明："+h.reason);
                    }
                    MaterialAlertDialogBuilder dialog = new MaterialAlertDialogBuilder(this)
                            .setTitle("物品 #" + id + " 更新歷程")
                            .setPositiveButton("關閉", null);
                    if (rows.length == 0) dialog.setMessage("尚無更新紀錄。升級前的原始資料會保留，但不會補造歷史紀錄。");
                    else dialog.setAdapter(new android.widget.ArrayAdapter<>(this,
                            android.R.layout.simple_list_item_1, rows), null);
                    dialog.show();
                });
            } catch (Exception e) { showReadError("無法讀取更新歷程"); }
        });
    }

    private static void appendChange(StringBuilder text, String label, String before, String after) {
        if (!java.util.Objects.equals(before, after))
            text.append("\n").append(label).append("：").append(value(before))
                    .append(" → ").append(value(after));
    }

    private void showClaims() {
        if (editingItem == null || saving) return;
        int id = editingItem.id;
        hideKeyboard();
        databaseExecutor.execute(() -> {
            try {
                List<Claim> claims = database.claims("/admin/items/"+id+"/claims");
                runOnUiThread(() -> {
                    if (!active() || editingItem == null || editingItem.id != id) return;
                    claims.sort((a,b)->Boolean.compare(!Workflow.REQUEST.equals(Workflow.claimState(a)), !Workflow.REQUEST.equals(Workflow.claimState(b))));
                    if (claims.size()==1) { showClaimDetail(claims.get(0)); return; }
                    String[] rows = new String[claims.size()];
                    for (int i = 0; i < claims.size(); i++) {
                        Claim c = claims.get(i);
                        rows[i] = "申請 #" + c.id + " · " + Workflow.claimState(c) + "\n" + formatter.format(new Date(c.createdAt))
                                + "\n認領說明：" + value(c.reason) + "\n點選查看詳情" + (Workflow.REQUEST.equals(Workflow.claimState(c)) && Workflow.accepting(editingItem) ? "及審核" : "");
                    }
                    MaterialAlertDialogBuilder dialog = new MaterialAlertDialogBuilder(this)
                            .setTitle("認領申請（" + rows.length + " 筆）").setPositiveButton("關閉", null);
                    if (rows.length == 0) dialog.setMessage("目前沒有這件物品的認領申請。");
                    else dialog.setItems(rows, (d, which) -> showClaimDetail(claims.get(which)));
                    dialog.show();
                });
            } catch (Exception e) { showReadError("無法讀取認領申請"); }
        });
    }

    private void showClaimDetail(Claim c) {
        MaterialAlertDialogBuilder dialog = new MaterialAlertDialogBuilder(this).setTitle("認領申請 #" + c.id + " · " + Workflow.claimState(c))
                .setMessage("聯絡方式：" + displayValue(c.contact)
                        + "\n認領說明：" + displayValue(c.reason)
                        + "\n外觀：" + displayValue(c.appearance)
                        + "\n顏色：" + displayValue(c.color)
                        + "\n品牌：" + displayValue(c.brand)
                        + "\n特殊標記：" + displayValue(c.specialMark)
                        + "\n遺失時間：" + displayValue(c.lostTime)
                        + "\n遺失地點：" + displayValue(c.lostPlace)
                        + (c.lostItemId > 0
                        ? "\n關聯遺失公告 #" + c.lostItemId
                        + " · " + value(c.lostItemName)
                        + " · " + value(c.lostItemPlace)
                        : ""))
                .setNeutralButton("關閉",null);
        if (editingItem != null && Workflow.accepting(editingItem) && Workflow.REQUEST.equals(Workflow.claimState(c))) {
            dialog.setPositiveButton("核對通過",(d,w)-> new MaterialAlertDialogBuilder(this)
                .setTitle("安排領取？").setMessage("通過後物品變為待領取；請確認申請人與關聯公告正確，實際交還時才結案。")
                .setNegativeButton("取消",null).setPositiveButton("確認",(a,b)->performWorkflow(()->database.decide(c.id,true,"核對通過"))).show());
            dialog.setNegativeButton("退回申請",(d,w)->reasonDialog("退回原因",reason->database.decide(c.id,false,reason)));
        }
        dialog.show();
    }

    private void showReadError(String text) {
        runOnUiThread(() -> { if (active()) Toast.makeText(this, text, Toast.LENGTH_SHORT).show(); });
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private void styleFilterControls() {
        int[][] states = new int[][] { new int[] { android.R.attr.state_checked }, new int[] {} };
        int green = ContextCompat.getColor(this, R.color.manage_green);
        int onGreen = ContextCompat.getColor(this, R.color.manage_on_green);
        int card = ContextCompat.getColor(this, R.color.manage_card);
        int ink = ContextCompat.getColor(this, R.color.manage_ink);
        for (int i = 0; i < filter.getChildCount(); i++) {
            if (!(filter.getChildAt(i) instanceof Chip)) continue;
            Chip chip = (Chip) filter.getChildAt(i);
            chip.setChipBackgroundColor(new ColorStateList(states, new int[] {green, card}));
            chip.setTextColor(new ColorStateList(states, new int[] {onGreen, ink}));
            chip.setCheckedIconTint(ColorStateList.valueOf(onGreen));
            chip.setEnsureMinTouchTargetSize(true);
        }
    }

    private void setSaving(boolean value) {
        saving = value;
        if (actionButton != null) actionButton.setEnabled(!value);
        findViewById(R.id.manageCancelPickup).setEnabled(!value);
        findViewById(R.id.manageWithdraw).setEnabled(!value);
        findViewById(R.id.manageClaims).setEnabled(!value);
        cancelButton.setEnabled(!value);
    }

    private void navigateBack() {
        if (saving) return;
        if (editingItem == null) {
            hideKeyboard();
            finish();
            return;
        }
        showList();
    }

    private void showList() {
        hideKeyboard();
        editingItem = null;
        editPhoto.setTag(null);
        editPhoto.setImageDrawable(null);
        editPanel.setVisibility(View.GONE);
        listPanel.setVisibility(View.VISIBLE);
        header.setText("校園失物招領");
    }

    private void hideKeyboard() {
        dismissPageKeyboard();
    }

    private static String value(String text) { return text == null ? "" : text; }
    private static String input(TextInputEditText input) {
        return input.getText() == null ? "" : input.getText().toString();
    }

    private static String displayValue(String text) {
        return text == null || text.trim().isEmpty()
                ? "未提供"
                : text.trim();
    }

    private void styleStatus(TextView badge, String status) {
        int bg = R.color.manage_soft, fg = R.color.manage_muted;
        if (PENDING.equals(status)) {
            bg = R.color.manage_pending_bg;
            fg = R.color.manage_pending_ink;
        } else if (REVIEW.equals(status)) {
            bg = R.color.manage_review_bg;
            fg = R.color.manage_review_ink;
        } else if (READY.equals(status)) {
            bg = R.color.manage_ready_bg; fg = R.color.manage_ready_ink;
        } else if (DONE.equals(status)) {
            bg = R.color.manage_done_bg;
            fg = R.color.manage_done_ink;
        }
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(ContextCompat.getColor(this, bg));
        shape.setCornerRadius(100f);
        badge.setBackground(shape);
        badge.setTextColor(ContextCompat.getColor(this, fg));
        badge.setText(value(status).isEmpty() ? "未設定" : status);
    }

    // 照片檔由發布功能存於 App 私有目錄；使用縮圖減少記憶體占用。
    private void loadPhoto(String path, ImageView image, TextView placeholder, int target) {
        String key = path == null || path.isEmpty() ? null : path + "|" + target;
        image.setTag(key);
        image.setImageDrawable(null);
        placeholder.setVisibility(View.VISIBLE);
        if (key == null) return;
        Bitmap cached = photoCache.get(key);
        if (cached != null) {
            image.setImageBitmap(cached);
            placeholder.setVisibility(View.GONE);
            return;
        }
        if (photoExecutor.isShutdown()) return;
        photoExecutor.execute(() -> {
            Bitmap result = null;
            try {
                result=database.adminPhoto(path,target);
            } catch (Exception ignored) { }
            if (result == null) return;
            photoCache.put(key, result);
            Bitmap display = result;
            runOnUiThread(() -> {
                if (active() && key.equals(image.getTag())) {
                    image.setImageBitmap(display);
                    placeholder.setVisibility(View.GONE);
                }
            });
        });
    }

    private class ItemAdapter extends BaseAdapter {
        @Override public int getCount() { return visibleItems.size(); }
        @Override public Item getItem(int position) { return visibleItems.get(position); }
        @Override public long getItemId(int position) { return getItem(position).id; }
        @Override public boolean hasStableIds() { return true; }

        @Override public View getView(int position, View convertView, ViewGroup parent) {
            View row = convertView;
            if (row == null) row = LayoutInflater.from(ManageActivity.this)
                    .inflate(R.layout.item_manage_card, parent, false);
            Item item = getItem(position);
            TextView name = row.findViewById(R.id.manageCardName);
            TextView place = row.findViewById(R.id.manageCardPlace);
            TextView meta = row.findViewById(R.id.manageCardMeta);
            TextView status = row.findViewById(R.id.manageCardStatus);
            ImageView photo = row.findViewById(R.id.manageCardPhoto);
            TextView noPhoto = row.findViewById(R.id.manageCardNoPhoto);
            name.setText(value(item.name));
            place.setText("地點：" + value(item.place));
            meta.setText(value(item.type) + " · " + formatter.format(new Date(item.timeMillis))
                    + (requestCounts.getOrDefault(item.id,0)>0 ? "\n待審核 " + requestCounts.get(item.id) + " 筆" : ""));
            styleStatus(status, item.status); status.setText(Workflow.displayStatus(item));
            TextView cardId = row.findViewById(R.id.manageCardId);
            cardId.setText("#" + item.id);
            MaterialButton edit = row.findViewById(R.id.manageCardEdit);
            MaterialButton quick = row.findViewById(R.id.manageCardQuickReturn);
            edit.setOnClickListener(v -> openEditor(item));
            edit.setEnabled(!saving);
            quick.setVisibility((PENDING.equals(item.status) || READY.equals(item.status) || REVIEW.equals(item.status)) ? View.VISIBLE : View.GONE);
            quick.setText(REVIEW.equals(item.status) ? "處理申請" : "確認交還");
            row.setOnClickListener(v -> openEditor(item));
            quick.setEnabled(!saving);
            quick.setOnClickListener(v -> { if (REVIEW.equals(item.status)) { openEditor(item); showClaims(); } else confirmQuickReturn(item); });
            loadPhoto(item.photoPath, photo, noPhoto, 160);
            return row;
        }
    }

    @Override protected void onDestroy() {
        databaseExecutor.shutdown();
        photoExecutor.shutdownNow();
        photoCache.evictAll();
        if (isFinishing()) AdminGate.lock();
        super.onDestroy();
    }
}

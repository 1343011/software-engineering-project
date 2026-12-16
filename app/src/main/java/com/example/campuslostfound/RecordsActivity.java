package com.example.campuslostfound;

import android.content.Intent;
import android.os.Bundle;
import android.widget.*;
import android.view.View;
import androidx.core.content.ContextCompat;
import androidx.core.view.*;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import java.text.SimpleDateFormat;
import java.util.*;

public class RecordsActivity extends KeyboardActivity {
    private LinearLayout list;
    private MaterialButton refresh;
    private boolean claims, busy;
    private RemoteRepository repo;
    private int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    private int color(int id){return ContextCompat.getColor(this,id);}
    private TextView label(LinearLayout parent,String text,int size,boolean bold){
        TextView t=new TextView(this);t.setText(text);t.setTextSize(size);t.setTextColor(color(R.color.home_ink));t.setPadding(0,dp(4),0,dp(4));if(bold)t.setTypeface(null,android.graphics.Typeface.BOLD);parent.addView(t);return t;
    }
    private MaterialButton button(LinearLayout parent,String text,Runnable action){
        MaterialButton b=new MaterialButton(this);b.setText(text);b.setMinHeight(dp(48));b.setOnClickListener(v->action.run());parent.addView(b);return b;
    }
    private MaterialButton secondary(LinearLayout parent,String text,Runnable action,boolean compact){
        MaterialButton b=new MaterialButton(this,null,com.google.android.material.R.attr.materialButtonOutlinedStyle);
        b.setText(text);b.setTextColor(color(R.color.home_green));b.setMinHeight(dp(48));b.setOnClickListener(v->action.run());
        parent.addView(b,new LinearLayout.LayoutParams(compact?-2:-1,-2));return b;
    }
    @Override protected void onCreate(Bundle b){
        super.onCreate(b);repo=new RemoteRepository(this);claims=getIntent().getBooleanExtra("claims",false);
        WindowCompat.enableEdgeToEdge(getWindow());
        LinearLayout root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);root.setBackgroundColor(color(R.color.home_bg));setContentView(root);
        ViewCompat.setOnApplyWindowInsetsListener(root,(v,insets)->{androidx.core.graphics.Insets x=insets.getInsets(WindowInsetsCompat.Type.systemBars()|WindowInsetsCompat.Type.displayCutout());v.setPadding(x.left+dp(18),x.top+dp(8),x.right+dp(18),x.bottom);return insets;});
        ViewCompat.requestApplyInsets(root);
        boolean light=(getResources().getConfiguration().uiMode & 0x30)!=0x20;
        WindowCompat.getInsetsController(getWindow(),root).setAppearanceLightStatusBars(light);
        WindowCompat.getInsetsController(getWindow(),root).setAppearanceLightNavigationBars(light);
        secondary(root,"‹ 返回",this::finish,true);
        label(root,claims?"我的認領紀錄":"我的發布紀錄",26,true);
        label(root,"此裝置的紀錄。換裝置或清除 App 資料後無法取回。",14,false);
        refresh=secondary(root,"重新整理",this::load,false);
        ScrollView scroll=new ScrollView(this);root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        list=new LinearLayout(this);list.setOrientation(LinearLayout.VERTICAL);scroll.addView(list);
        load();
    }
    private boolean active(){return !isFinishing()&&!isDestroyed();}
    private void load(){
        if(busy)return;busy=true;refresh.setEnabled(false);list.removeAllViews();label(list,"正在讀取…",16,false);
        new Thread(()->{try{
            List<Item> items=claims?Collections.emptyList():repo.items("/my/items");
            List<Claim> requests=claims?repo.claims("/my/claims"):Collections.emptyList();
            runOnUiThread(()->{if(!active())return;busy=false;refresh.setEnabled(true);list.removeAllViews();
                if(claims){if(requests.isEmpty())label(list,"尚無認領申請，請先尋找失物。",16,false);for(Claim c:requests)claimCard(c);}
                else{if(items.isEmpty())label(list,"尚無發布紀錄。",16,false);for(Item i:items)itemCard(i);}
            });
        }catch(Exception e){runOnUiThread(()->{if(!active())return;busy=false;refresh.setEnabled(true);list.removeAllViews();label(list,e.getMessage(),16,false);
            button(list,"重試",this::load);});}}).start();
    }
    private LinearLayout card(){
        MaterialCardView c=new MaterialCardView(this);c.setRadius(dp(18));c.setCardElevation(0);c.setCardBackgroundColor(color(R.color.home_outer));c.setStrokeColor(color(R.color.home_line));c.setStrokeWidth(dp(1));
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.bottomMargin=dp(12);list.addView(c,lp);
        LinearLayout inner=new LinearLayout(this);inner.setOrientation(LinearLayout.VERTICAL);inner.setPadding(dp(16),dp(12),dp(16),dp(12));c.addView(inner);return inner;
    }
    private void itemCard(Item i){
        LinearLayout c=card();label(c,i.name,20,true);label(c,i.type+" · "+Workflow.displayStatus(i)+"  #"+i.id,15,true);
        label(c,i.place+" · "+new SimpleDateFormat("yyyy/MM/dd HH:mm",Locale.TAIWAN).format(new Date(i.timeMillis)),14,false);
        if(i.closedByFoundId>0)label(c,"已透過拾獲公告 #"+i.closedByFoundId+" 完成交還",14,false);
        if(i.sourceLostId>0)label(c,"可能關聯遺失公告 #"+i.sourceLostId,14,false);
        if(Workflow.WAIT.equals(i.status)){
            if("遺失".equals(i.type)){
                button(c,"查看可能相符物品",()->startActivity(new Intent(this,SearchActivity.class).putExtra("related_lost_id",i.id).putExtra("match_name",i.name).putExtra("match_place",i.place).putExtra("match_category",i.category).putExtra("match_time",i.timeMillis)));
                secondary(c,"我已自行找回",()->confirm("確認已自行找回？",()->repo.ownAction(i,"close",i.name,i.place)),false);
            }else label(c,"請妥善保管物品並定期查看本頁；交還由管理者確認。",14,false);
            secondary(c,"編輯公告",()->editItem(i),false);secondary(c,"撤回公告",()->confirm("撤回後將不再顯示於公開搜尋。",()->repo.ownAction(i,"withdraw",i.name,i.place)),false);
        }else if(Workflow.REVIEW.equals(i.status))label(c,"已有申請，等待管理者核對。",14,false);
        else if(Workflow.READY.equals(i.status))label(c,"已安排領取，等待管理者確認交還。",14,false);
    }
    private void claimCard(Claim c){
        LinearLayout p=card();label(p,c.itemName==null?"物品 #"+c.itemId:c.itemName,20,true);
        String state=Workflow.claimState(c);label(p,"申請 #"+c.id+" · "+(c.waitingOther?"已有其他申請者待領取":state),15,true);
        if(c.lostItemId>0)label(p,"關聯公告："+c.lostItemName+" #"+c.lostItemId,14,false);
        if(Workflow.APPROVED.equals(state))label(p,"請依照下列方式完成領取：\n"+c.pickup+"\n聯絡："+c.pickupContact,16,false);
        else if(Workflow.REQUEST.equals(state)){label(p,c.waitingOther?"若其他申請未完成交還，管理者可重新開放。":"等待管理者核對，請稍後重新整理。",14,false);button(p,"撤回申請",()->confirm("確定撤回這筆申請？",()->repo.cancelClaim(c.id)));}
        else if(c.decisionReason!=null)label(p,"處理說明："+c.decisionReason,14,false);
    }
    private void editItem(Item i){
        LinearLayout p=new LinearLayout(this);p.setOrientation(LinearLayout.VERTICAL);p.setPadding(dp(24),0,dp(24),0);
        EditText name=new EditText(this);name.setHint("物品名稱");name.setText(i.name);p.addView(name);
        EditText place=new EditText(this);place.setHint("地點");place.setText(i.place);p.addView(place);
        new MaterialAlertDialogBuilder(this).setTitle("編輯公告").setView(p).setNegativeButton("取消",null).setPositiveButton("儲存",(d,w)->{String n=name.getText().toString(),l=place.getText().toString();mutate(()->repo.ownAction(i,"edit",n,l));}).show();
    }
    private void confirm(String s,Runnable r){new MaterialAlertDialogBuilder(this).setTitle(s).setNegativeButton("取消",null).setPositiveButton("確認",(d,w)->mutate(r)).show();}
    private void mutate(Runnable r){if(busy)return;busy=true;new Thread(()->{try{r.run();runOnUiThread(()->{if(active()){busy=false;Toast.makeText(this,"已完成",Toast.LENGTH_SHORT).show();load();}});}catch(Exception e){runOnUiThread(()->{if(active()){busy=false;Toast.makeText(this,e.getMessage(),Toast.LENGTH_LONG).show();load();}});}}).start();}
}

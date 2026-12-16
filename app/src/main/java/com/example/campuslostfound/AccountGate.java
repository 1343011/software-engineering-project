package com.example.campuslostfound;
import android.text.InputType;
import android.widget.*;
import androidx.appcompat.app.AppCompatActivity;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

final class AccountGate {
    static void requireAdmin(AppCompatActivity a,Runnable action){
        RemoteRepository r=new RemoteRepository(a);
        LinearLayout panel=new LinearLayout(a);panel.setOrientation(LinearLayout.VERTICAL);int pad=(int)(24*a.getResources().getDisplayMetrics().density);panel.setPadding(pad,0,pad,0);
        EditText user=new EditText(a);user.setSingleLine();user.setHint("管理者帳號");user.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);panel.addView(user);
        EditText pass=new EditText(a);pass.setSingleLine();pass.setHint("管理者密碼");pass.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);panel.addView(pass);
        androidx.appcompat.app.AlertDialog d=new MaterialAlertDialogBuilder(a).setTitle("管理者登入").setView(panel).setNegativeButton("取消",null).setPositiveButton("登入",null).create();
        d.setOnShowListener(x->d.getButton(-1).setOnClickListener(v->{
            String u=user.getText().toString().trim(),p=pass.getText().toString();
            if(u.isEmpty()||p.length()<8){pass.setError("請輸入管理者帳號及密碼");return;}
            d.getButton(-1).setEnabled(false);
            new Thread(()->{try{r.loginAdmin(u,p);a.runOnUiThread(()->{if(!a.isFinishing()&&!a.isDestroyed()&&d.isShowing()){d.dismiss();action.run();}});}
            catch(Exception e){a.runOnUiThread(()->{if(!a.isFinishing()&&!a.isDestroyed()&&d.isShowing()){d.getButton(-1).setEnabled(true);pass.setError(e.getMessage());}});}}).start();
        }));d.show();
    }
    static void connectionSettings(AppCompatActivity a,Runnable refresh){
        RemoteRepository r=new RemoteRepository(a);EditText address=new EditText(a);address.setText(r.url());address.setSingleLine();
        new MaterialAlertDialogBuilder(a).setTitle("進階連線設定").setMessage("僅供開發或展示環境設定。切換伺服器將顯示該伺服器的紀錄。").setView(address)
            .setPositiveButton("儲存",(d,w)->{try{r.configure(address.getText().toString().trim());refresh.run();}catch(Exception e){Toast.makeText(a,e.getMessage(),Toast.LENGTH_LONG).show();}})
            .setNegativeButton("取消",null).show();
    }
}

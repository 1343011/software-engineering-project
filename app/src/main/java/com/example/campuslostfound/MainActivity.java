package com.example.campuslostfound;

import android.content.Intent;
import android.content.res.Configuration;
import android.os.Bundle;
import android.view.View;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends AppCompatActivity {
    private final ExecutorService recordsExecutor = Executors.newSingleThreadExecutor();
    private boolean recordsLoading;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        WindowCompat.enableEdgeToEdge(getWindow());
        setContentView(R.layout.activity_main);
        View root = findViewById(R.id.main);
        ViewCompat.setOnApplyWindowInsetsListener(root, (v, insets) -> {
            Insets safe = insets.getInsets(WindowInsetsCompat.Type.systemBars()
                    | WindowInsetsCompat.Type.displayCutout());
            v.setPadding(safe.left, safe.top, safe.right, safe.bottom);
            return insets;
        });
        ViewCompat.requestApplyInsets(root);
        boolean light = (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                != Configuration.UI_MODE_NIGHT_YES;
        WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView())
                .setAppearanceLightStatusBars(light);
        WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView())
                .setAppearanceLightNavigationBars(light);

        findViewById(R.id.home_lost).setOnClickListener(v ->
                startActivity(new Intent(this, SearchActivity.class)));
        findViewById(R.id.home_found).setOnClickListener(v -> new MaterialAlertDialogBuilder(this)
            .setTitle("我撿到了物品").setItems(new String[]{"先查找失主","直接發布拾獲物品"},(d,w)->{
                if(w==0){Intent i=new Intent(this,SearchActivity.class);i.putExtra("search_type",Status.LOST);startActivity(i);}
                else openPublish(Status.FOUND);
            }).show());
        findViewById(R.id.home_find_owner).setVisibility((getApplicationInfo().flags & android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE)!=0?View.VISIBLE:View.GONE);
        findViewById(R.id.home_find_owner).setOnClickListener(v -> AccountGate.connectionSettings(this,()->{}));
        findViewById(R.id.home_publish_lost).setOnClickListener(v -> openPublish(Status.LOST));
        findViewById(R.id.home_manage).setOnClickListener(v ->
                AdminGate.open(this));
        findViewById(R.id.home_records).setOnClickListener(v -> showRecords());
        findViewById(R.id.home_claims).setOnClickListener(v -> showClaimRecords());
        if(getIntent().getBooleanExtra("show_records",false)){getIntent().removeExtra("show_records");showRecords();}
    }

    @Override protected void onNewIntent(Intent intent){
        super.onNewIntent(intent);setIntent(intent);
        if(intent.getBooleanExtra("show_records",false)){intent.removeExtra("show_records");showRecords();}
    }
    private void openPublish(String type) {
        launchPublish(type);
    }
    private void launchPublish(String type) {
        Intent intent = new Intent(this, PublishActivity.class);
        intent.putExtra("home_publish_type", type);
        startActivity(intent);
    }

    private void showRecords(){startActivity(new Intent(this,RecordsActivity.class));}
    private void showClaimRecords(){startActivity(new Intent(this,RecordsActivity.class).putExtra("claims",true));}
    @Override protected void onDestroy(){recordsExecutor.shutdown();super.onDestroy();}
}

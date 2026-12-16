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

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Locale;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.concurrent.Executors;
import android.content.Intent;

public class PublishActivity extends KeyboardActivity {

    private EditText mEditTextName;
    private EditText mEditTextTime;
    private EditText mEditTextPlace;
    private RadioGroup radioGroup;
    private ImageView imageView;

    private com.google.android.material.chip.ChipGroup categories,custody;
    private EditText custodyDetail;
    private Uri mCameraUri;       // 相機要寫入的檔案
    private boolean submitting;
    private final java.util.concurrent.ExecutorService executor=Executors.newSingleThreadExecutor();
    private Calendar mCalendar;   // 選到的時間，還沒選就是 null
    private Uri mPhotoUri;        // 選到的照片，還沒選就是 null
    private ActivityResultLauncher<String> mPhotoLauncher;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        androidx.core.view.WindowCompat.enableEdgeToEdge(getWindow());
        setContentView(R.layout.activity_publish);

        // 保留發布功能，只修正狀態列、瀏海與鍵盤的安全邊界。
        View content = findViewById(android.R.id.content);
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

        mEditTextName = findViewById(R.id.editTextName);
        mEditTextName.setImeHintLocales(android.os.LocaleList.forLanguageTags("zh-TW"));
        mEditTextTime = findViewById(R.id.editTextTime);
        mEditTextPlace = findViewById(R.id.editTextPlace);
        mEditTextPlace.setImeHintLocales(android.os.LocaleList.forLanguageTags("zh-TW"));
        radioGroup = findViewById(R.id.radioGroup);
        // 首頁依用途預選類別，仍可由使用者自行切換。
        if (savedInstanceState == null) {
            String type = getIntent().getStringExtra("home_publish_type");
            if ("拾獲".equals(type)) radioGroup.check(R.id.radioFound);
            else if ("遺失".equals(type)) radioGroup.check(R.id.radioLost);
        }
        imageView = findViewById(R.id.imageView);
        findViewById(R.id.publishBack).setOnClickListener(v -> leave());
        getOnBackPressedDispatcher().addCallback(this,new androidx.activity.OnBackPressedCallback(true){@Override public void handleOnBackPressed(){leave();}});
        if(savedInstanceState==null&&getIntent().hasExtra("suggested_name"))mEditTextName.setText(getIntent().getStringExtra("suggested_name"));

        mPhotoLauncher = registerForActivityResult(
                new ActivityResultContracts.GetContent(), uri -> {
                    if (uri != null) {
                        findViewById(R.id.publishRemovePhoto).setVisibility(View.VISIBLE);
                        mPhotoUri = uri;
                        imageView.setImageURI(uri);
                        imageView.setVisibility(View.VISIBLE);
                        ((android.widget.Button) findViewById(R.id.publishPhotoButton)).setText("更換照片");
                    }
                });
        categories=findViewById(R.id.publishCategories);
        for(String c:CategoryOptions.CATEGORIES)CategoryOptions.add(categories,c,true);
        if(savedInstanceState==null){CategoryOptions.choose(categories,getIntent().getStringExtra("suggested_category"));((EditText)findViewById(R.id.publishContact)).setText(new RemoteRepository(this).lastContact());}
        custody=findViewById(R.id.publishCustody);
        CategoryOptions.add(custody,"已交至招領處",true);
        CategoryOptions.add(custody,"暫由我保管",true);
        custodyDetail=findViewById(R.id.publishCustodyDetail);
        custodyDetail.setImeHintLocales(android.os.LocaleList.forLanguageTags("zh-TW"));
        com.google.android.material.chip.ChipGroup places=findViewById(R.id.publishPlaces);
        for(String place:new String[]{"圖書館","教穡大樓","學生活動中心","其他"}) {
            CategoryOptions.add(places,place,false).setOnClickListener(v->{if("其他".equals(place)){mEditTextPlace.setText("");mEditTextPlace.requestFocus();}else mEditTextPlace.setText(place);});
        }
        String type=getIntent().getStringExtra("home_publish_type");
        boolean fixed="拾獲".equals(type)||"遺失".equals(type);
        if(fixed){radioGroup.check("拾獲".equals(type)?R.id.radioFound:R.id.radioLost);radioGroup.setVisibility(View.GONE);findViewById(R.id.publishTypeLabel).setVisibility(View.GONE);}
        radioGroup.setOnCheckedChangeListener((g,id)->updateType());
        updateType();
        mCalendar=Calendar.getInstance();
        if(savedInstanceState!=null){
            mCalendar.setTimeInMillis(savedInstanceState.getLong("chosen_time",mCalendar.getTimeInMillis()));
            CategoryOptions.choose(categories,savedInstanceState.getString("category"));
            CategoryOptions.choose(custody,savedInstanceState.getString("custody"));
            String savedPhoto=savedInstanceState.getString("photo_uri");
            if(savedPhoto!=null){mPhotoUri=Uri.parse(savedPhoto);imageView.setImageURI(mPhotoUri);imageView.setVisibility(View.VISIBLE);findViewById(R.id.publishRemovePhoto).setVisibility(View.VISIBLE);}
        }
        refreshTime();
        // 相機把原尺寸照片寫進檔案，之後和相簿照片走同一套處理流程。
        if(savedInstanceState!=null&&savedInstanceState.getString("camera_uri")!=null)mCameraUri=Uri.parse(savedInstanceState.getString("camera_uri"));
        ActivityResultLauncher<Uri> camera=registerForActivityResult(new ActivityResultContracts.TakePicture(),saved->{
            if(saved&&mCameraUri!=null){mPhotoUri=mCameraUri;imageView.setImageURI(mPhotoUri);imageView.setVisibility(View.VISIBLE);findViewById(R.id.publishRemovePhoto).setVisibility(View.VISIBLE);((android.widget.Button)findViewById(R.id.publishPhotoButton)).setText("更換照片");}
        });
        findViewById(R.id.publishCamera).setOnClickListener(v->{try{
            File dir=new File(getCacheDir(),"camera");dir.mkdirs();
            mCameraUri=androidx.core.content.FileProvider.getUriForFile(this,getPackageName()+".fileprovider",new File(dir,System.nanoTime()+".jpg"));
            camera.launch(mCameraUri);
        }catch(Exception e){Toast.makeText(this,"此裝置無法開啟相機，請選擇相簿",Toast.LENGTH_LONG).show();}});
        findViewById(R.id.publishRemovePhoto).setOnClickListener(v->{mPhotoUri=null;imageView.setImageDrawable(null);imageView.setVisibility(View.GONE);v.setVisibility(View.GONE);});
    }

    private void updateType(){
        boolean found=radioGroup.getCheckedRadioButtonId()==R.id.radioFound;
        ((android.widget.TextView)findViewById(R.id.publishTitle)).setText(found?"發布拾獲物品":"發布遺失物品");
        findViewById(R.id.publishCustodyPanel).setVisibility(found?View.VISIBLE:View.GONE);
    }

    private void refreshTime(){mEditTextTime.setText(new SimpleDateFormat("yyyy/MM/dd HH:mm",Locale.TAIWAN).format(mCalendar.getTime()));}

    @Override protected void onSaveInstanceState(Bundle out){
        super.onSaveInstanceState(out);
        if(mCalendar!=null)out.putLong("chosen_time",mCalendar.getTimeInMillis());
        out.putString("category",CategoryOptions.selected(categories));
        out.putString("custody",CategoryOptions.selected(custody));
        if(mPhotoUri!=null)out.putString("photo_uri",mPhotoUri.toString());
        if(mCameraUri!=null)out.putString("camera_uri",mCameraUri.toString());
    }

    @Override protected void onDestroy(){executor.shutdown();super.onDestroy();}


    // 選擇照片
    public void pick(View v) {
        mPhotoLauncher.launch("image/*");
    }

    // 選擇時間：先選日期，再選時間
    public void pickTime(View v) {
        Calendar now = mCalendar == null ? Calendar.getInstance() : (Calendar)mCalendar.clone();
        DatePickerDialog picker = new DatePickerDialog(this, (dateView, year, month, day) -> {
            new TimePickerDialog(this, (timeView, hour, minute) -> {
                mCalendar = Calendar.getInstance();
                mCalendar.set(year, month, day, hour, minute);
                mCalendar.set(Calendar.SECOND, 0);
                SimpleDateFormat format =
                        new SimpleDateFormat("yyyy/MM/dd HH:mm", Locale.TAIWAN);
                mEditTextTime.setText(format.format(mCalendar.getTime()));
            }, now.get(Calendar.HOUR_OF_DAY), now.get(Calendar.MINUTE), true).show();
        }, now.get(Calendar.YEAR), now.get(Calendar.MONTH),
                now.get(Calendar.DAY_OF_MONTH));
        picker.getDatePicker().setMaxDate(System.currentTimeMillis());picker.show();
    }

    // 送出
    public void submit(View v) {
        if(submitting)return;
        EditText contactField=findViewById(R.id.publishContact);
        String contact=contactField.getText().toString().trim();
        if(!(android.util.Patterns.EMAIL_ADDRESS.matcher(contact).matches()||contact.matches("\\+?[0-9 ()-]{7,24}"))){contactField.setError("請輸入有效電話或電子郵件");return;}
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

        String category=CategoryOptions.selected(categories);
        if(category==null){Toast.makeText(this,"請選擇物品類別",Toast.LENGTH_SHORT).show();return;}
        boolean found=radioGroup.getCheckedRadioButtonId()==R.id.radioFound;
        String method=CategoryOptions.selected(custody);
        String detail=custodyDetail.getText().toString().trim();
        if(found && (method==null || detail.isEmpty())){custodyDetail.setError("請選擇保管方式並填寫領取地點");return;}
        Item item = new Item();
        item.type=found?"拾獲":"遺失";
        item.name=name;item.timeMillis=mCalendar.getTimeInMillis();item.place=place;
        item.sourceLostId=found?getIntent().getIntExtra("source_lost_id",0):0;item.category=category;item.custody=found?method+" · "+detail:null;
        Uri photo=mPhotoUri;
        submitting=true;
        View button=findViewById(R.id.publishSubmit);button.setEnabled(false);
        executor.execute(() -> {
            try {
                if(photo!=null)item.photoPath=copyPhoto(photo);
                long id=new RemoteRepository(this).publish(item,contact);
                if(item.photoPath!=null)new File(item.photoPath).delete();
                runOnUiThread(()->{
                    if(isFinishing()||isDestroyed())return;
                    new com.google.android.material.dialog.MaterialAlertDialogBuilder(this).setTitle("發布成功")
                        .setMessage("物品 #"+id+" 已發布至共用平台。"+(found?"請妥善保管物品，定期查看我的發布紀錄；實際交還由管理者確認。":"可從首頁查看我的發布紀錄，並尋找可能相符的拾獲物品。"))
                        .setCancelable(false).setNegativeButton("查看發布紀錄",(d,w)->{Intent i=new Intent(this,MainActivity.class);i.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP);i.putExtra("show_records",true);startActivity(i);finish();})
                        .setPositiveButton("返回首頁",(d,w)->{Intent i=new Intent(this,MainActivity.class);i.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP);startActivity(i);finish();}).show();
                });
            }catch(Exception e){
                if(item.photoPath!=null)new File(item.photoPath).delete();
                runOnUiThread(()->{if(!isFinishing()&&!isDestroyed()){submitting=false;button.setEnabled(true);Toast.makeText(this,e.getMessage()==null?"發布失敗，請重試":e.getMessage(),Toast.LENGTH_LONG).show();}});
            }
        });
    }
    private void leave(){
        if(submitting)return;
        if(mEditTextName.length()==0&&mEditTextPlace.length()==0&&((EditText)findViewById(R.id.publishContact)).length()==0&&mPhotoUri==null){finish();return;}
        new com.google.android.material.dialog.MaterialAlertDialogBuilder(this).setTitle("放棄未發布的資料？").setNegativeButton("繼續填寫",null).setPositiveButton("放棄",(d,w)->finish()).show();
    }
    private String copyPhoto(Uri uri) throws IOException {
        File file=new File(getCacheDir(),"photo_"+System.nanoTime()+".jpg");
        try {
            // Validate input size, decode only real images, and re-encode to JPEG.
            byte[] data;
            try(InputStream in=getContentResolver().openInputStream(uri);java.io.ByteArrayOutputStream out=new java.io.ByteArrayOutputStream()){
                if(in==null)throw new IOException("照片無法讀取");
                byte[] buf=new byte[8192];int n;while((n=in.read(buf))!=-1){if(out.size()+n>20*1024*1024)throw new IOException("照片大小不可超過 20 MB");out.write(buf,0,n);}data=out.toByteArray();
            }
            android.graphics.BitmapFactory.Options o=new android.graphics.BitmapFactory.Options();o.inJustDecodeBounds=true;
            android.graphics.BitmapFactory.decodeByteArray(data,0,data.length,o);
            if(o.outWidth<=0||o.outHeight<=0)throw new IOException("不是有效的圖片");
            o.inSampleSize=1;while(Math.max(o.outWidth,o.outHeight)/o.inSampleSize>1600)o.inSampleSize*=2;o.inJustDecodeBounds=false;
            android.graphics.Bitmap image=android.graphics.BitmapFactory.decodeByteArray(data,0,data.length,o);
            if(image==null)throw new IOException("照片無法讀取");
            // 重新壓縮會遺失拍攝方向，先依 EXIF 轉正。
            int orientation=new android.media.ExifInterface(new java.io.ByteArrayInputStream(data)).getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION,1);
            int degrees=orientation==6?90:orientation==3?180:orientation==8?270:0;
            if(degrees!=0){
                android.graphics.Matrix matrix=new android.graphics.Matrix();matrix.postRotate(degrees);
                android.graphics.Bitmap rotated=android.graphics.Bitmap.createBitmap(image,0,0,image.getWidth(),image.getHeight(),matrix,true);
                image.recycle();image=rotated;
            }
            try(OutputStream out=new FileOutputStream(file)){if(!image.compress(android.graphics.Bitmap.CompressFormat.JPEG,85,out))throw new IOException("照片轉換失敗");}finally{image.recycle();}
            if(file.length()>5*1024*1024)throw new IOException("照片大小不可超過 5 MB");
            return file.getAbsolutePath();
        }catch(Exception e){file.delete();throw e instanceof IOException?(IOException)e:new IOException("照片無法處理");}
    }
}

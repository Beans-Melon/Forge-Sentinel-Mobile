package com.codelinecore.forgesentinel;

import android.app.*;
import android.os.*;
import android.content.*;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.*;
import android.widget.*;
import java.util.Locale;

public class MainActivity extends Activity {
    private final int ORANGE=0xffff6600, BG=0xff101114, CARD=0xff1e2025, MUTED=0xffa9aab0;
    private final Handler handler=new Handler(Looper.getMainLooper());
    private TextView memory, storage, battery, thermal, status;
    private ProgressBar memBar, storageBar, batteryBar;
    private boolean active;
    private final Runnable tick=new Runnable(){public void run(){if(active){refresh();handler.postDelayed(this,2000);}}};
    private int dp(float n){return (int)(n*getResources().getDisplayMetrics().density+.5f);}
    private GradientDrawable bg(int color,int radius){GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(radius));return d;}
    private TextView text(String s,int size,int color,boolean bold){TextView t=new TextView(this);t.setText(s);t.setTextSize(size);t.setTextColor(color);if(bold)t.setTypeface(Typeface.DEFAULT,Typeface.BOLD);return t;}
    private LinearLayout vertical(){LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.VERTICAL);return l;}
    private void add(LinearLayout l,View v,int margin){LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.bottomMargin=dp(margin);l.addView(v,p);}
    private ProgressBar meter(){ProgressBar p=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);p.setMax(100);p.setProgressTintList(android.content.res.ColorStateList.valueOf(ORANGE));return p;}
    private TextView metric(LinearLayout parent,String label,ProgressBar p){LinearLayout c=vertical();c.setPadding(dp(16),dp(13),dp(16),dp(13));c.setBackground(bg(CARD,14));add(c,text(label,12,MUTED,true),5);TextView v=text("Reading…",23,ORANGE,true);add(c,v,5);if(p!=null)add(c,p,0);add(parent,c,10);return v;}
    private void button(LinearLayout root,String title,Runnable action){Button b=new Button(this);b.setAllCaps(false);b.setText(title);b.setTextColor(Color.WHITE);b.setTextSize(16);b.setBackgroundTintList(android.content.res.ColorStateList.valueOf(ORANGE));b.setOnClickListener(v->action.run());add(root,b,10);}
    @Override public void onCreate(Bundle state){super.onCreate(state);getWindow().setStatusBarColor(BG);getWindow().setNavigationBarColor(BG);
        ScrollView scroll=new ScrollView(this);scroll.setFillViewport(true);scroll.setBackgroundColor(BG);LinearLayout root=vertical();root.setPadding(dp(18),dp(18),dp(18),dp(24));
        if(Build.VERSION.SDK_INT>=35){root.setOnApplyWindowInsetsListener((v,insets)->{android.graphics.Insets i=insets.getInsets(WindowInsets.Type.systemBars());v.setPadding(dp(18)+i.left,dp(18)+i.top,dp(18)+i.right,dp(24)+i.bottom);return insets;});}
        scroll.addView(root);setContentView(scroll);
        ImageView logo=new ImageView(this);logo.setImageResource(R.drawable.fs_logo);logo.setScaleType(ImageView.ScaleType.FIT_CENTER);LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,dp(190));root.addView(logo,lp);
        add(root,text("MOBILE EDITION  •  v0.10",12,MUTED,true),18);add(root,text("Device overview",24,Color.WHITE,true),12);
        memBar=meter();memory=metric(root,"MEMORY",memBar);storageBar=meter();storage=metric(root,"INTERNAL STORAGE",storageBar);batteryBar=meter();battery=metric(root,"BATTERY",batteryBar);thermal=metric(root,"BATTERY TEMPERATURE",null);
        button(root,"Scan device",()->showScan());button(root,"Hardware information",()->showHardware());button(root,"Open Android storage settings",()->openSetting(android.provider.Settings.ACTION_INTERNAL_STORAGE_SETTINGS));button(root,"Open battery settings",()->openSetting(android.provider.Settings.ACTION_BATTERY_SAVER_SETTINGS));
        status=text("Live readings • Updated while open",12,MUTED,false);add(root,status,12);add(root,text("CodeLineCore  |  Local diagnostics only\nNo root access. No data uploaded.",12,MUTED,false),0);refresh();}
    private void openSetting(String action){try{startActivity(new Intent(action));}catch(Exception e){new AlertDialog.Builder(this).setMessage("This settings screen is not available on your device.").setPositiveButton("OK",null).show();}}
    private ActivityManager.MemoryInfo mem(){ActivityManager.MemoryInfo m=new ActivityManager.MemoryInfo();((ActivityManager)getSystemService(ACTIVITY_SERVICE)).getMemoryInfo(m);return m;}
    private String gib(long b){return String.format(Locale.US,"%.1f GiB",b/1073741824.0);}
    private int percent(long used,long total){return total>0?(int)Math.max(0,Math.min(100,Math.round(100.0*used/total))):0;}
    private Intent batteryIntent(){return registerReceiver(null,new IntentFilter(Intent.ACTION_BATTERY_CHANGED));}
    private String batteryStatus(Intent b){int s=b.getIntExtra(BatteryManager.EXTRA_STATUS,-1);switch(s){case BatteryManager.BATTERY_STATUS_CHARGING:return "Charging";case BatteryManager.BATTERY_STATUS_DISCHARGING:return "Discharging";case BatteryManager.BATTERY_STATUS_FULL:return "Full";case BatteryManager.BATTERY_STATUS_NOT_CHARGING:return "Not charging";default:return "Unknown";}}
    private void refresh(){ActivityManager.MemoryInfo m=mem();long used=m.totalMem-m.availMem;memory.setText(gib(used)+" / "+gib(m.totalMem));memBar.setProgress(percent(used,m.totalMem));StatFs fs=new StatFs(Environment.getDataDirectory().getPath());long total=fs.getTotalBytes(),avail=fs.getAvailableBytes();storage.setText(gib(total-avail)+" / "+gib(total));storageBar.setProgress(percent(total-avail,total));Intent b=batteryIntent();if(b!=null){int level=b.getIntExtra(BatteryManager.EXTRA_LEVEL,-1),scale=b.getIntExtra(BatteryManager.EXTRA_SCALE,0);battery.setText(level>=0&&scale>0?percent(level,scale)+"%  ·  "+batteryStatus(b):"Unavailable");batteryBar.setProgress(level>=0?percent(level,scale):0);int temp=b.getIntExtra(BatteryManager.EXTRA_TEMPERATURE,Integer.MIN_VALUE);thermal.setText(temp==Integer.MIN_VALUE?"Unavailable":String.format(Locale.US,"%.1f °C",temp/10.0));}else{battery.setText("Unavailable");thermal.setText("Unavailable");}}
    private void showScan(){refresh();ActivityManager.MemoryInfo m=mem();StatFs fs=new StatFs(Environment.getDataDirectory().getPath());String msg="Memory: "+memory.getText()+"\nAndroid low-memory flag: "+(m.lowMemory?"Active":"Not active")+"\nAvailable internal space: "+gib(fs.getAvailableBytes())+"\nBattery: "+battery.getText()+"\nBattery temperature: "+thermal.getText()+"\nSecurity patch: "+Build.VERSION.SECURITY_PATCH+"\n\nThis is a diagnostic snapshot, not a malware scan or repair.";new AlertDialog.Builder(this).setTitle("Device diagnostic results").setMessage(msg).setPositiveButton("Close",null).show();}
    private void showHardware(){String msg="Manufacturer: "+Build.MANUFACTURER+"\nModel: "+Build.MODEL+"\nAndroid: "+Build.VERSION.RELEASE+" (API "+Build.VERSION.SDK_INT+")\nSecurity patch: "+Build.VERSION.SECURITY_PATCH+"\nSupported ABIs: "+String.join(", ",Build.SUPPORTED_ABIS)+"\nLogical processors available: "+Runtime.getRuntime().availableProcessors()+"\nUptime since boot: "+(SystemClock.elapsedRealtime()/60000)+" min";if(Build.VERSION.SDK_INT>=31)msg+="\nSoC: "+Build.SOC_MANUFACTURER+" "+Build.SOC_MODEL;new AlertDialog.Builder(this).setTitle("Hardware information").setMessage(msg).setPositiveButton("Close",null).show();}
    @Override protected void onStart(){super.onStart();active=true;handler.removeCallbacks(tick);handler.post(tick);}
    @Override protected void onStop(){active=false;handler.removeCallbacks(tick);super.onStop();}
}

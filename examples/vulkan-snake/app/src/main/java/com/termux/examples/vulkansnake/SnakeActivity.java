package com.termux.examples.vulkansnake;

import android.app.*;
import android.os.*;
import android.content.*;
import android.graphics.Color;
import android.graphics.Typeface;
import android.media.*;
import android.view.*;
import android.widget.*;
import org.json.*;

/** Platform Java UI; the game surface never uses Canvas or OpenGL. */
public final class SnakeActivity extends Activity {
    public static final int ID_SURFACE=0x00be0001,ID_START=0x00be0002,ID_SAVE=0x00be0003,ID_LOAD=0x00be0004,ID_SETTINGS=0x00be0005,ID_RESET=0x00be0006,ID_SCORE=0x00be0007;
    public static final int ID_SPEED=0x00be0010,ID_WRAP=0x00be0011,ID_GRID=0x00be0012,ID_SOUND=0x00be0013,ID_HAPTIC=0x00be0014;
    private SharedPreferences preferences;
    private final Handler handler=new Handler(Looper.getMainLooper());
    private TextView score,graphics;
    private Button start;
    private GameSurface surface;
    private boolean playing,wrap,grid,sound,haptic;
    private int speed,highScore;
    private ToneGenerator tone;
    AlertDialog settingsDialog,overDialog;
    private final Runnable tick=new Runnable(){public void run(){
        if(!playing)return;int result=GameNative.step();updateHud();
        if(result<0){playing=false;updateHud();saveGame(false);overDialog=new AlertDialog.Builder(SnakeActivity.this).setTitle("游戏结束").setMessage("本局得分 "+GameNative.state()[6]+" · 最高分 "+highScore).setPositiveButton("再来一局",(d,w)->newGame(true)).setNegativeButton("保留棋盘",null).show();return;}
        if(result>0){if(sound&&tone!=null)tone.startTone(ToneGenerator.TONE_PROP_BEEP,70);if(haptic){Vibrator vibrator=(Vibrator)getSystemService(VIBRATOR_SERVICE);if(vibrator!=null&&vibrator.hasVibrator())vibrator.vibrate(VibrationEffect.createOneShot(25,VibrationEffect.DEFAULT_AMPLITUDE));}}
        handler.postDelayed(this,new int[]{220,140,90}[speed]);
    }};
    private final Runnable hud=new Runnable(){public void run(){updateHud();handler.postDelayed(this,800);}};
    @Override public void onCreate(Bundle state){
        super.onCreate(state);getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);preferences=getSharedPreferences("rainbow_snake",MODE_PRIVATE);readSettings();
        if(!loadGame(false))GameNative.reset((int)System.nanoTime(),wrap,grid);
        try{tone=new ToneGenerator(AudioManager.STREAM_MUSIC,25);}catch(RuntimeException ignored){}
        LinearLayout root=column();root.setBackgroundColor(0xff08101e);TextView title=label("彩虹贪吃蛇",25);title.setTypeface(null,Typeface.BOLD);root.addView(title);
        score=label("",16);score.setId(ID_SCORE);root.addView(score);graphics=label("正在初始化 Vulkan…",12);graphics.setSingleLine(true);graphics.setEllipsize(android.text.TextUtils.TruncateAt.END);root.addView(graphics);
        TextView hint=label("每节身体独立颜色 · 点击开始，滑动棋盘或使用方向键",12);hint.setTextColor(0xff9bb1cb);root.addView(hint);
        surface=new GameSurface();surface.setId(ID_SURFACE);root.addView(surface,new LinearLayout.LayoutParams(-1,0,1));
        LinearLayout actions=row();start=button(actions,"开始",ID_START,()->{if(playing)pauseGame();else{if(GameNative.state()[7]==0)newGame(false);playing=true;handler.removeCallbacks(tick);handler.postDelayed(tick,new int[]{220,140,90}[speed]);updateHud();}});
        button(actions,"重开",ID_RESET,()->{pauseGame();new AlertDialog.Builder(this).setMessage("重新开始本局？现有存档会在下次保存时更新。").setPositiveButton("重开",(d,w)->newGame(false)).setNegativeButton("取消",null).show();});
        button(actions,"存档",ID_SAVE,()->saveGame(true));button(actions,"读档",ID_LOAD,()->{pauseGame();if(loadGame(true))updateHud();});button(actions,"设置",ID_SETTINGS,this::showSettings);root.addView(actions);
        LinearLayout up=row();button(up,"↑",0,()->GameNative.turn(0));root.addView(up);LinearLayout horizontal=row();button(horizontal,"←",0,()->GameNative.turn(3));button(horizontal,"↓",0,()->GameNative.turn(2));button(horizontal,"→",0,()->GameNative.turn(1));root.addView(horizontal);
        setContentView(root);updateHud();
    }
    private void readSettings(){speed=Math.max(0,Math.min(2,preferences.getInt("speed",1)));wrap=preferences.getBoolean("wrap",false);grid=preferences.getBoolean("grid",true);sound=preferences.getBoolean("sound",true);haptic=preferences.getBoolean("haptic",false);highScore=Math.max(0,preferences.getInt("highScore",0));}
    public void pauseGame(){playing=false;handler.removeCallbacks(tick);if(start!=null)updateHud();}
    private void newGame(boolean run){pauseGame();GameNative.reset((int)System.nanoTime(),wrap,grid);if(run){playing=true;handler.postDelayed(tick,new int[]{220,140,90}[speed]);}updateHud();}
    public void saveGame(boolean notify){
        try{int[] state=GameNative.state();JSONArray array=new JSONArray();for(int value:state)array.put(value);JSONObject saved=new JSONObject().put("version",1).put("state",array).put("savedAt",System.currentTimeMillis());highScore=Math.max(highScore,state[6]);boolean ok=preferences.edit().putString("save.v1",saved.toString()).putInt("highScore",highScore).putInt("speed",speed).putBoolean("wrap",wrap).putBoolean("grid",grid).putBoolean("sound",sound).putBoolean("haptic",haptic).commit();if(notify)Toast.makeText(this,ok?"已保存本局和设置":"保存失败，请检查存储空间",Toast.LENGTH_SHORT).show();}
        catch(JSONException error){if(notify)Toast.makeText(this,"无法序列化存档",Toast.LENGTH_LONG).show();}
    }
    public boolean loadGame(boolean notify){
        String text=preferences.getString("save.v1","");if(text.isEmpty()){if(notify)Toast.makeText(this,"还没有存档",Toast.LENGTH_SHORT).show();return false;}
        try{JSONObject saved=new JSONObject(text);if(saved.getInt("version")!=1)throw new JSONException("version");JSONArray array=saved.getJSONArray("state");if(array.length()>1168)throw new JSONException("size");int[] state=new int[array.length()];for(int i=0;i<state.length;i++)state[i]=array.getInt(i);if(!GameNative.restore(state))throw new JSONException("invalid native state");GameNative.options(wrap,grid);if(notify)Toast.makeText(this,"已恢复存档，点击继续",Toast.LENGTH_SHORT).show();return true;}
        catch(JSONException error){if(notify)Toast.makeText(this,"存档损坏，未覆盖当前棋盘",Toast.LENGTH_LONG).show();return false;}
    }
    private void showSettings(){
        pauseGame();LinearLayout fields=column();fields.setPadding(dp(16),dp(8),dp(16),dp(8));TextView speedLabel=new TextView(this);speedLabel.setText("速度");fields.addView(speedLabel);Spinner difficulty=new Spinner(this);difficulty.setId(ID_SPEED);difficulty.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,new String[]{"休闲 · 220ms","标准 · 140ms","极速 · 90ms"}));difficulty.setSelection(speed);fields.addView(difficulty);
        CheckBox walls=check(fields,"穿越边界",ID_WRAP,wrap),lines=check(fields,"显示网格",ID_GRID,grid),audio=check(fields,"吃到食物时音效",ID_SOUND,sound),vibration=check(fields,"触觉反馈",ID_HAPTIC,haptic);
        settingsDialog=new AlertDialog.Builder(this).setTitle("游戏设置").setView(fields).setPositiveButton("应用",(d,w)->{speed=difficulty.getSelectedItemPosition();wrap=walls.isChecked();grid=lines.isChecked();sound=audio.isChecked();haptic=vibration.isChecked();GameNative.options(wrap,grid);saveGame(false);updateHud();}).setNegativeButton("取消",null).show();
    }
    private void updateHud(){
        if(score==null)return;int[] state=GameNative.state();highScore=Math.max(highScore,state[6]);score.setText("分数 "+state[6]+"   最高 "+highScore+"   长度 "+state[3]+"   "+(playing?"游戏中":state[7]==0?"已结束":"已暂停"));if(start!=null)start.setText(playing?"暂停":"继续");
        try{JSONObject info=new JSONObject(GameNative.info());String error=info.optString("error");graphics.setText(error.isEmpty()?"Vulkan · "+info.optString("device")+" · "+info.optLong("frames")+" 帧":error);}catch(JSONException error){graphics.setText("Vulkan 状态读取失败");}
    }
    @Override protected void onResume(){super.onResume();handler.post(hud);}
    @Override protected void onPause(){pauseGame();handler.removeCallbacks(hud);saveGame(false);super.onPause();}
    @Override protected void onDestroy(){handler.removeCallbacksAndMessages(null);if(settingsDialog!=null)settingsDialog.dismiss();if(overDialog!=null)overDialog.dismiss();if(tone!=null)tone.release();super.onDestroy();}
    private TextView label(String text,int size){TextView view=new TextView(this);view.setText(text);view.setTextColor(Color.WHITE);view.setTextSize(size);view.setPadding(dp(14),dp(2),dp(14),dp(2));return view;}
    private LinearLayout column(){LinearLayout v=new LinearLayout(this);v.setOrientation(LinearLayout.VERTICAL);return v;}
    private LinearLayout row(){LinearLayout v=new LinearLayout(this);v.setGravity(Gravity.CENTER);return v;}
    private Button button(LinearLayout row,String text,int id,Runnable action){Button v=new Button(this);v.setText(text);v.setAllCaps(false);v.setTextSize(14);if(id!=0)v.setId(id);v.setOnClickListener(view->action.run());row.addView(v,new LinearLayout.LayoutParams(0,dp(44),1));return v;}
    private CheckBox check(LinearLayout parent,String text,int id,boolean checked){CheckBox view=new CheckBox(this);view.setId(id);view.setText(text);view.setChecked(checked);parent.addView(view);return view;}
    private int dp(int value){return Math.round(value*getResources().getDisplayMetrics().density);}

    private final class GameSurface extends SurfaceView implements SurfaceHolder.Callback {
        volatile boolean running;Thread worker;float downX,downY;
        GameSurface(){super(SnakeActivity.this);getHolder().addCallback(this);setContentDescription("Vulkan 彩色贪吃蛇棋盘");setOnTouchListener((v,event)->{if(event.getActionMasked()==MotionEvent.ACTION_DOWN){downX=event.getX();downY=event.getY();return true;}if(event.getActionMasked()==MotionEvent.ACTION_UP){float x=event.getX()-downX,y=event.getY()-downY;if(Math.abs(x)+Math.abs(y)>dp(20))GameNative.turn(Math.abs(x)>Math.abs(y)?x>0?1:3:y>0?2:0);v.performClick();return true;}return true;});}
        public void surfaceCreated(SurfaceHolder holder) { }
        public void surfaceChanged(SurfaceHolder holder,int format,int width,int height){
            if(worker!=null||width<=0||height<=0)return;running=true;worker=new Thread(()->{try{if(GameNative.open(holder.getSurface()))while(running&&!Thread.currentThread().isInterrupted()){if(!GameNative.render())break;SystemClock.sleep(33);}}finally{GameNative.close();}},"snake-vulkan");worker.start();
        }
        public void surfaceDestroyed(SurfaceHolder holder){running=false;Thread thread=worker;if(thread!=null){thread.interrupt();try{thread.join(2500);}catch(InterruptedException error){Thread.currentThread().interrupt();}}worker=null;}
    }
}

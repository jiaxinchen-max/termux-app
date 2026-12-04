package com.termux.examples.vulkansnake;

import android.app.*;
import android.os.*;
import android.content.*;
import android.graphics.Bitmap;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.*;
import org.json.*;

/** Framework-only instrumentation so the same project builds inside the device IDE without test libraries. */
public final class SnakeAcceptance extends Instrumentation {
    private Bundle arguments;
    private SnakeActivity activity;
    private final List<String> checks=new ArrayList<>();
    @Override public void onCreate(Bundle arguments){this.arguments=arguments==null?new Bundle():arguments;start();}
    @Override public void onStart(){
        Bundle result=new Bundle();
        try{
            Context target=getTargetContext();activity=(SnakeActivity)startActivitySync(new Intent(target,SnakeActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TASK));
            await(()->{JSONObject info=new JSONObject(GameNative.info());return info.getLong("frames")>=12&&!info.getString("device").equals("not initialized");},20000,"Vulkan frames");
            JSONObject graphics=new JSONObject(GameNative.info());check(graphics.getString("backend").equals("Vulkan")&&graphics.getString("error").isEmpty(),"real Vulkan surface without fallback");String expectedHost=arguments.getString("expectedHost","");if(!expectedHost.isEmpty())check(expectedHost.equals(graphics.getString("buildHost")),"native build host "+expectedHost);
            File expectation=new File(target.getFilesDir(),"acceptance-save.json");
            if(arguments.getString("phase","exercise").equals("resume")){
                int[] wanted=array(new JSONArray(read(expectation)));check(Arrays.equals(wanted,GameNative.state()),"save restored in fresh target process");
                android.content.SharedPreferences prefs=target.getSharedPreferences("rainbow_snake",0);check(prefs.getInt("speed",-1)==2&&prefs.getBoolean("wrap",false)&&!prefs.getBoolean("grid",true)&&!prefs.getBoolean("sound",true),"settings persist across process restart");
            }else{
                runOnMainSync(()->activity.pauseGame());GameNative.reset(123,false,true);GameNative.turn(3);check(GameNative.state()[5]==1,"reverse direction rejected");
                check(GameNative.step()==0&&GameNative.step()==0&&GameNative.step()==1,"native C movement and food");int[] checkpoint=GameNative.state();check(checkpoint[3]==6&&checkpoint[6]==10,"growth and score");
                int[] damaged=checkpoint.clone();damaged[18]=damaged[16];damaged[19]=damaged[17];check(!GameNative.restore(damaged)&&Arrays.equals(checkpoint,GameNative.state()),"corrupt save leaves current state intact");
                for(int i=0;i<40&&GameNative.state()[7]!=0;i++)GameNative.step();check(GameNative.state()[7]==0,"wall collision");GameNative.reset(456,true,true);for(int i=0;i<40;i++)GameNative.step();check(GameNative.state()[7]==1,"wraparound option");check(GameNative.restore(checkpoint),"restore playable checkpoint");
                runOnMainSync(()->activity.findViewById(SnakeActivity.ID_SETTINGS).performClick());waitForIdleSync();
                runOnMainSync(()->{
                    AlertDialog dialog=activity.settingsDialog;((Spinner)dialog.findViewById(SnakeActivity.ID_SPEED)).setSelection(2);((CheckBox)dialog.findViewById(SnakeActivity.ID_WRAP)).setChecked(true);((CheckBox)dialog.findViewById(SnakeActivity.ID_GRID)).setChecked(false);((CheckBox)dialog.findViewById(SnakeActivity.ID_SOUND)).setChecked(false);((CheckBox)dialog.findViewById(SnakeActivity.ID_HAPTIC)).setChecked(false);dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
                });await(()->GameNative.state()[8]==1&&GameNative.state()[9]==0,3000,"Java settings update native options");
                runOnMainSync(()->{View board=activity.findViewById(SnakeActivity.ID_SURFACE);long t=SystemClock.uptimeMillis();MotionEvent down=MotionEvent.obtain(t,t,MotionEvent.ACTION_DOWN,100,180,0),up=MotionEvent.obtain(t,t+100,MotionEvent.ACTION_UP,100,40,0);board.dispatchTouchEvent(down);board.dispatchTouchEvent(up);down.recycle();up.recycle();});check(GameNative.state()[5]==0,"Java swipe controls C direction");
                GameNative.step();int ticks=GameNative.state()[13];runOnMainSync(()->activity.findViewById(SnakeActivity.ID_START).performClick());await(()->GameNative.state()[13]>=ticks+3,4000,"Java game loop");runOnMainSync(()->activity.findViewById(SnakeActivity.ID_START).performClick());int paused=GameNative.state()[13];SystemClock.sleep(300);check(GameNative.state()[13]==paused,"pause stops simulation");
                runOnMainSync(()->activity.findViewById(SnakeActivity.ID_SAVE).performClick());int[] saved=GameNative.state();JSONObject persisted=new JSONObject(target.getSharedPreferences("rainbow_snake",0).getString("save.v1","{}"));check(Arrays.equals(saved,array(persisted.getJSONArray("state"))),"Java save serializes native state");write(expectation,new JSONArray(saved).toString());
            }
            long frame=new JSONObject(GameNative.info()).getLong("frames");await(()->new JSONObject(GameNative.info()).getLong("frames")>frame+5,5000,"present updated board");
            final int[] location=new int[4];runOnMainSync(()->{View board=activity.findViewById(SnakeActivity.ID_SURFACE);board.getLocationOnScreen(location);location[2]=board.getWidth();location[3]=board.getHeight();});
            Bitmap screenshot=getUiAutomation().takeScreenshot();check(screenshot!=null,"Vulkan screenshot available");JSONObject info=new JSONObject(GameNative.info());int[] state=GameNative.state();Set<Integer> pixels=new HashSet<>();
            for(int i=0;i<state[3];i++){int x=location[0]+Math.round((info.getInt("boardX")+(state[16+i*2]+.5f)*info.getInt("cell"))*location[2]/info.getInt("width")),y=location[1]+Math.round((info.getInt("boardY")+(state[17+i*2]+.5f)*info.getInt("cell"))*location[3]/info.getInt("height"));check(x>=0&&y>=0&&x<screenshot.getWidth()&&y<screenshot.getHeight(),"segment pixel bounds "+i);pixels.add(screenshot.getPixel(x,y)&0xffffff);}
            check(pixels.size()==state[3]&&info.getInt("distinctColors")==state[3],"every body segment has a distinct rendered color");
            String phase=arguments.getString("phase","exercise");try(FileOutputStream output=new FileOutputStream(new File(target.getCacheDir(),"snake-"+phase+".png"))){screenshot.compress(Bitmap.CompressFormat.PNG,100,output);}screenshot.recycle();
            JSONObject metrics=new JSONObject().put("phase",phase).put("checks",new JSONArray(checks)).put("vulkan",info).put("screenshot_distinct_segment_colors",pixels.size()).put("state",new JSONArray(state));write(new File(target.getCacheDir(),"snake-"+phase+".json"),metrics.toString(2));
            result.putString("stream","PASS "+checks.size()+" checks\n"+metrics.toString());runOnMainSync(()->activity.finish());finish(Activity.RESULT_OK,result);
        }catch(Throwable error){android.util.Log.e("SnakeAcceptance","Failed",error);result.putString("stream","FAIL "+error+"\n"+android.util.Log.getStackTraceString(error));if(activity!=null)runOnMainSync(()->activity.finish());finish(Activity.RESULT_CANCELED,result);}
    }
    private interface Condition {boolean get()throws Exception;}
    private void await(Condition condition,long timeout,String name)throws Exception{long end=SystemClock.uptimeMillis()+timeout;while(SystemClock.uptimeMillis()<end){if(condition.get()){checks.add(name);return;}SystemClock.sleep(40);}throw new AssertionError("Timed out: "+name+"; "+GameNative.info());}
    private void check(boolean value,String name){if(!value)throw new AssertionError(name);checks.add(name);}
    private int[] array(JSONArray values)throws JSONException{int[] a=new int[values.length()];for(int i=0;i<a.length;i++)a[i]=values.getInt(i);return a;}
    private String read(File file)throws IOException{try(InputStream in=new FileInputStream(file);ByteArrayOutputStream out=new ByteArrayOutputStream()){byte[] data=new byte[4096];int n;while((n=in.read(data))!=-1)out.write(data,0,n);return out.toString("UTF-8");}}
    private void write(File file,String text)throws IOException{try(OutputStream out=new FileOutputStream(file)){out.write(text.getBytes(java.nio.charset.StandardCharsets.UTF_8));}}
}

package lab.control;
import android.app.Activity;
import android.os.*;
import android.media.*;
import android.util.Log;
import android.widget.TextView;

/** Control de sensibilidad. Petición transitoria de foco en un AVD de laboratorio. */
public final class Inicio extends Activity {
    private boolean once;
    @Override protected void onCreate(Bundle s){
        super.onCreate(s);
        TextView v=new TextView(this); v.setText("Control temporal de foco");setContentView(v);
    }
    @Override protected void onResume(){
        super.onResume();
        if(!"ranchu".equals(Build.HARDWARE) || !getIntent().getBooleanExtra("laboratorio",false)){finish();return;}
        if(once)return;
        once=true;
        getWindow().getDecorView().postDelayed(()->{
            AudioManager manager=getSystemService(AudioManager.class);
            AudioAttributes attrs=new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build();
            AudioFocusRequest r=new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                .setAudioAttributes(attrs).setOnAudioFocusChangeListener(k->{}).build();
            Log.i("ReferenciaBruma","control="+manager.requestAudioFocus(r));
            new Handler(Looper.getMainLooper()).postDelayed(()->{
                manager.abandonAudioFocusRequest(r);finish();
            },900);
        },250);
    }
}

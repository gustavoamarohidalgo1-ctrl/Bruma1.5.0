package lab.receptor;

import android.app.*;
import android.content.*;
import android.media.*;
import android.media.session.*;
import android.os.*;
import android.util.Log;
import android.widget.TextView;

/** Test de convivencia para AVD sin altavoces físicos. No registra entrada de audio. */
public final class Inicio extends Activity {
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (!"ranchu".equals(Build.HARDWARE) || !getIntent().getBooleanExtra("laboratorio", false)) {finish();return;}
        TextView text = new TextView(this);
        text.setText("Referencia local de audio · Emulador");
        setContentView(text);
        startForegroundService(new Intent(this, Referencia.class));
    }
    public static final class Referencia extends Service {
        private AudioManager manager;
        private AudioFocusRequest focus;
        private AudioTrack track;
        private MediaSession sesion;
        private void estado(boolean activo){
            PlaybackState s = new PlaybackState.Builder()
                .setActions(PlaybackState.ACTION_PAUSE|PlaybackState.ACTION_PLAY|PlaybackState.ACTION_PLAY_PAUSE)
                .setState(activo?PlaybackState.STATE_PLAYING:PlaybackState.STATE_PAUSED,
                         PlaybackState.PLAYBACK_POSITION_UNKNOWN,activo?1f:0f)
                .build();
            sesion.setPlaybackState(s);
        }
        private final Handler timer = new Handler(Looper.getMainLooper());
        private void event(String text) { Log.i("MandosBruma",text); }
        private void focusChanged(int value) {
            event("cambio="+value);
            if (track == null) return;
            if (value < 0) track.pause();
            else if (value==AudioManager.AUDIOFOCUS_GAIN) track.play();
        }
        @Override public void onCreate() {
            super.onCreate();
            if (!"ranchu".equals(Build.HARDWARE)) {stopSelf();return;}
            NotificationChannel channel = new NotificationChannel("lab","Medición",NotificationManager.IMPORTANCE_LOW);
            channel.setSound(null,null);
            channel.enableVibration(false);
            getSystemService(NotificationManager.class).createNotificationChannel(channel);
            Notification n=new Notification.Builder(this,"lab").setSmallIcon(android.R.drawable.ic_media_play)
                .setContentTitle("Referencia de laboratorio").setOnlyAlertOnce(true).build();
            startForeground(22,n);
            AudioAttributes attributes=new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build();
            manager=getSystemService(AudioManager.class);
            focus=new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN).setAudioAttributes(attributes)
                .setWillPauseWhenDucked(true).setOnAudioFocusChangeListener(this::focusChanged).build();
            int r=manager.requestAudioFocus(focus);
            event("concesion="+r);
            if(r!=AudioManager.AUDIOFOCUS_REQUEST_GRANTED){stopSelf();return;}
            final int rate=44100;
            short[] tone=new short[rate];
            for(int i=0;i<rate;i++) tone[i]=(short)Math.round(5500*Math.sin(2*Math.PI*2100*i/rate));
            AudioFormat format=new AudioFormat.Builder().setSampleRate(rate).setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build();
            track=new AudioTrack.Builder().setAudioAttributes(attributes).setAudioFormat(format)
                .setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(2*tone.length).build();
            if (track.write(tone,0,tone.length)!=tone.length || track.setLoopPoints(0,rate,-1)!=AudioTrack.SUCCESS) {
                event("sin_referencia");stopSelf();return;
            }
            track.play();
            sesion=new MediaSession(this,"ReceptorLocal");
            sesion.setPlaybackToLocal(attributes);
            sesion.setCallback(new MediaSession.Callback(){
                @Override public void onPause(){
                    track.pause();estado(false);event("orden=pausa");
                }
                @Override public void onPlay(){
                    track.play();estado(true);event("orden=seguir");
                }
            },timer);
            estado(true);
            sesion.setActive(true);
            event("inicio=2100");
            timer.postDelayed(this::stopSelf,120000);
        }
        @Override public int onStartCommand(Intent i,int f,int id){return START_NOT_STICKY;}
        @Override public void onDestroy(){
            timer.removeCallbacksAndMessages(null);
            if(sesion!=null){sesion.release();sesion=null;}
            if (track!=null){ track.stop();track.release();track=null; }
            if (manager!=null && focus!=null) manager.abandonAudioFocusRequest(focus);
            super.onDestroy();
        }
        @Override public IBinder onBind(Intent i){return null;}
    }
}

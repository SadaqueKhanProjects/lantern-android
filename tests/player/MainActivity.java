package test.lantern.player;

import android.app.Activity;
import android.graphics.Color;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.SystemClock;
import android.util.Log;
import android.view.Gravity;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.VideoView;
import java.util.Locale;

/** Play only the local fixture. Changing the capture policy requires a fresh player. */
public final class MainActivity extends Activity {
    private VideoView video;
    private TextView clock;
    private boolean paused;
    private boolean visible;
    private boolean timing;

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (!visible) return;
            int position = Math.max(0, video.getCurrentPosition());
            if (timing && video.isPlaying()) {
                // Only this separate fixture app emits a clock. Never include the media or its name.
                Log.i("LanternFixture", SystemClock.elapsedRealtime() + "," + position);
            }
            clock.setText(String.format(Locale.ROOT, "%s · %.1f s · Tap to restart",
                    paused ? "Paused" : "Fixture", position / 1000f));
            clock.postDelayed(this, 200);
        }
    };

    private TextView bar(String text, int color) {
        TextView label = new TextView(this);
        int pad = Math.round(8 * getResources().getDisplayMetrics().density);
        label.setPadding(pad, pad, pad, pad);
        label.setGravity(Gravity.CENTER);
        label.setTextSize(15);
        label.setTextColor(color);
        label.setText(text);
        return label;
    }

    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        boolean blocked = getIntent().getBooleanExtra("block", false);
        timing = getIntent().getBooleanExtra("timing", false);
        LinearLayout frame = new LinearLayout(this);
        frame.setOrientation(LinearLayout.VERTICAL);
        frame.setBackgroundColor(Color.rgb(14, 28, 36));
        TextView title = bar(blocked ? "Local video · sharing blocked" : "Local video · sharing allowed",
                blocked ? Color.rgb(255, 171, 117) : Color.rgb(114, 222, 191));
        video = new VideoView(this);
        video.setKeepScreenOn(true);
        video.setAudioFocusRequest(AudioManager.AUDIOFOCUS_NONE);
        video.setAudioAttributes(new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                .setAllowedCapturePolicy(blocked ? AudioAttributes.ALLOW_CAPTURE_BY_NONE
                        : AudioAttributes.ALLOW_CAPTURE_BY_ALL)
                .build());

        FrameLayout wrapper = new FrameLayout(this);
        wrapper.addView(video, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
        clock = bar("Loading…", Color.rgb(255, 196, 126));
        frame.addView(title, -1, -2);
        frame.addView(wrapper, new LinearLayout.LayoutParams(-1, 0, 1f));
        frame.addView(clock, -1, -2);
        setContentView(frame);

        video.setOnClickListener(v -> {
            paused = !paused;
            if (paused) video.pause();
            else video.start();
        });
        clock.setOnClickListener(v -> {
            video.seekTo(0);
            paused = false;
            video.start();
        });
        video.setOnErrorListener((mp, what, extra) -> {
            title.setText("Playback error " + what + " / " + extra);
            return true;
        });
        video.setOnPreparedListener(mp -> {
            mp.setLooping(true);
            if (visible && !paused) video.start();
        });
        video.setVideoURI(Uri.parse("android.resource://" + getPackageName() + "/" + R.raw.dialogue));
    }

    // A visible split-screen window can lose focus without being stopped.
    @Override protected void onStart() {
        super.onStart();
        visible = true;
        if (!paused) video.start();
        clock.post(tick);
    }

    @Override protected void onStop() {
        visible = false;
        clock.removeCallbacks(tick);
        video.pause();
        super.onStop();
    }

    @Override protected void onDestroy() {
        video.stopPlayback();
        super.onDestroy();
    }
}

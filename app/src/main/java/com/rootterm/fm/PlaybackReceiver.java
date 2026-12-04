package com.rootterm.fm;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** 通知栏播放控制：上一首 / 暂停 / 下一首 / 停止。 */
public class PlaybackReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || intent.getAction() == null) {
            return;
        }
        MusicPlayer p = MusicPlayer.get();
        p.attach(context);
        String a = intent.getAction();
        if (MusicPlayer.ACTION_TOGGLE.equals(a)) {
            p.toggle();
        } else if (MusicPlayer.ACTION_NEXT.equals(a)) {
            p.next();
        } else if (MusicPlayer.ACTION_PREV.equals(a)) {
            p.prev();
        } else if (MusicPlayer.ACTION_STOP.equals(a)) {
            p.stop();
        }
    }
}

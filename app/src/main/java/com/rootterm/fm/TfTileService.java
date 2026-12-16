package com.rootterm.fm;

import android.os.Build;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

/**
 * 快捷设置磁贴：下拉通知面板里一键开关「局域网文件服务」。
 *
 * <p>开启后共享 /sdcard（端口 8080 起），磁贴副标题会显示 http://ip:port。</p>
 */
public class TfTileService extends TileService {

    @Override
    public void onStartListening() {
        super.onStartListening();
        refresh();
    }

    @Override
    public void onClick() {
        super.onClick();
        if (LanFileServer.isSharedRunning()) {
            LanFileServer.stopShared();
            XiaomiIsland.hide(this, "lan");
        } else {
            boolean ok = LanFileServer.startShared();
            String url = LanFileServer.sharedUrl();
            if (ok && url != null) {
                XiaomiIsland.show(this, "lan", "局域网文件服务", url);
            }
        }
        refresh();
    }

    private void refresh() {
        try {
            Tile t = getQsTile();
            if (t == null) {
                return;
            }
            boolean on = LanFileServer.isSharedRunning();
            t.setState(on ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE);
            if (Build.VERSION.SDK_INT >= 29) {
                String url = on ? LanFileServer.sharedUrl() : null;
                t.setSubtitle(url == null ? "点按开启 · 共享 /sdcard" : url);
            }
            t.updateTile();
        } catch (Throwable ignored) {
        }
    }
}

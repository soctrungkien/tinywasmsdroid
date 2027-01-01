package id.tinydroid.suite;

import android.app.*;
import android.content.*;
import android.content.pm.*;
import android.graphics.drawable.Icon;
import android.media.*;
import android.media.session.*;
import android.net.*;
import android.net.nsd.*;
import android.net.wifi.*;
import android.os.*;
import android.telephony.*;
import java.util.*;
import java.util.concurrent.*;

/** What a phone has around the app: volume, channels, a SIM card, Wi-Fi, alarms. */
class Handset {
    static void eq(Object a, Object b) { Suite.eq(a, b); }
    static final LinkedBlockingQueue<String> log = new LinkedBlockingQueue<>();
    static void heard(String... w) throws Exception { for (String x : w) eq(log.poll(5, TimeUnit.SECONDS), x); eq(log.poll(50, TimeUnit.MILLISECONDS), null); }

    /** What somebody hears who opens a page for an answer */
    static String page(Suite s, Intent i, String... taps) throws Exception { return Phonebook.ask(s, new Intent(s, Phonebook.Request.class).putExtra("i", i), taps); }
    static void all(Suite s) {
        Handler main = new Handler(Looper.getMainLooper());
        s.test("volume", () -> {
            log.clear();
            AudioManager m = s.getSystemService(AudioManager.class); final int M = AudioManager.STREAM_MUSIC;
            eq(m.getStreamMaxVolume(M), 15); eq(m.getStreamMaxVolume(AudioManager.STREAM_RING), 7); eq(m.getStreamMinVolume(M), 0); eq(m.getStreamVolume(M), 15);
            BroadcastReceiver r = new BroadcastReceiver() { @Override public void onReceive(Context c, Intent i) { log.add(i.getIntExtra("android.media.EXTRA_VOLUME_STREAM_TYPE", -1) + ": " + i.getIntExtra("android.media.EXTRA_PREV_VOLUME_STREAM_VALUE", -1) + " " + i.getIntExtra("android.media.EXTRA_VOLUME_STREAM_VALUE", -1)); } };
            s.registerReceiver(r, new IntentFilter("android.media.VOLUME_CHANGED_ACTION"));
            m.setStreamVolume(M, 6, 0); eq(m.getStreamVolume(M), 6); heard("3: 15 6"); m.adjustStreamVolume(M, AudioManager.ADJUST_RAISE, 0); heard("3: 6 7"); m.adjustVolume(AudioManager.ADJUST_LOWER, 0); heard("3: 7 6");
            m.adjustStreamVolume(M, AudioManager.ADJUST_MUTE, 0); heard("3: 6 0"); eq(m.isStreamMute(M), true); eq(m.getStreamVolume(M), 0); m.adjustStreamVolume(M, AudioManager.ADJUST_TOGGLE_MUTE, 0); heard("3: 0 6"); eq(m.isStreamMute(M), false);
            m.setStreamVolume(M, 99, 0); heard("3: 6 15"); m.adjustStreamVolume(M, AudioManager.ADJUST_RAISE, 0); heard(); m.setStreamVolume(AudioManager.STREAM_NOTIFICATION, 3, 0); heard("2: 7 3"); eq(m.getStreamVolume(AudioManager.STREAM_RING), 3); m.setStreamVolume(AudioManager.STREAM_RING, 7, 0); heard("2: 3 7");
            s.unregisterReceiver(r); m.setMode(AudioManager.MODE_IN_COMMUNICATION); eq(m.getMode(), 3); m.setMode(AudioManager.MODE_NORMAL); m.setSpeakerphoneOn(true); eq(m.isSpeakerphoneOn(), true); m.setSpeakerphoneOn(false);
            // is there something to hear?
            eq(m.isMusicActive(), false); AudioTrack t = new AudioTrack(M, 48000, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT, 96000, AudioTrack.MODE_STREAM); t.play(); t.write(new short[24000], 0, 24000); Thread.sleep(60); eq(m.isMusicActive(), true); t.release(); eq(m.isMusicActive(), false);
        });
        s.test("audio focus", () -> {
            log.clear();
            AudioManager m = s.getSystemService(AudioManager.class);
            AudioFocusRequest[] r = new AudioFocusRequest[4]; int[] gain = { AudioManager.AUDIOFOCUS_GAIN, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK, AudioManager.AUDIOFOCUS_GAIN };
            for (int i = 0; i < 4; i++) { String n = "abcd".substring(i, i + 1); r[i] = new AudioFocusRequest.Builder(gain[i]).setOnAudioFocusChangeListener(w -> log.add(n + w), main).build(); }
            eq(m.requestAudioFocus(r[0]), 1); heard(); eq(m.requestAudioFocus(r[0]), 1); heard(); eq(m.requestAudioFocus(r[1]), 1); heard("a-2"); eq(m.abandonAudioFocusRequest(r[1]), 1); heard("a1");
            m.requestAudioFocus(r[2]); heard("a-3"); m.requestAudioFocus(r[1]); heard("a-2", "c-2"); m.abandonAudioFocusRequest(r[1]); heard("c3"); m.abandonAudioFocusRequest(r[2]); heard("a1");
            // who has lost it for good does not get it back
            m.requestAudioFocus(r[3]); heard("a-1"); m.abandonAudioFocusRequest(r[3]); heard();
        });
        s.test("media session", () -> {
            log.clear();
            MediaSession x = new MediaSession(s, "test"); MediaController c = new MediaController(s, x.getSessionToken());
            MediaSession.Callback cb = new MediaSession.Callback() {
                @Override public void onPlay() { log.add("play"); } @Override public void onPause() { log.add("pause"); } @Override public void onSeekTo(long p) { log.add("seek " + p); } @Override public void onSkipToNext() { log.add("next"); }
                @Override public void onPlayFromMediaId(String id, Bundle b) { log.add("id " + id + " " + b.getInt("n")); } @Override public void onCustomAction(String a, Bundle b) { log.add("custom " + a); }
                @Override public void onCommand(String w, Bundle b, ResultReceiver r) { r.send(7, null); }
            };
            x.setCallback(cb, main); x.setFlags(3); x.setActive(true); eq(c.getPlaybackState(), null); eq(c.getMetadata(), null); eq(c.getPackageName(), s.getPackageName()); eq(c.getTag(), "test");
            MediaController.Callback e = new MediaController.Callback() { @Override public void onPlaybackStateChanged(PlaybackState p) { log.add("state " + p.getState()); } @Override public void onMetadataChanged(MediaMetadata m) { log.add("title " + m.getString(MediaMetadata.METADATA_KEY_TITLE)); } @Override public void onSessionDestroyed() { log.add("over"); } };
            c.registerCallback(e, main);
            x.setMetadata(new MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE, "Song").putLong(MediaMetadata.METADATA_KEY_DURATION, 90000).build()); heard("title Song");
            x.setPlaybackState(new PlaybackState.Builder().setActions(PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE | PlaybackState.ACTION_PLAY_PAUSE | PlaybackState.ACTION_SKIP_TO_NEXT).setState(PlaybackState.STATE_PLAYING, 1000, 1).build()); heard("state 3");
            // time goes on for those who look
            Thread.sleep(200); long p = c.getPlaybackState().getPosition(); eq(p >= 1190 && p < 3000, true); eq(c.getMetadata().getLong(MediaMetadata.METADATA_KEY_DURATION), 90000L);
            MediaController.TransportControls t = c.getTransportControls(); t.pause(); t.play(); t.seekTo(4321); t.skipToNext(); Bundle b = new Bundle(); b.putInt("n", 5); t.playFromMediaId("one", b); t.sendCustomAction("like", null); heard("pause", "play", "seek 4321", "next", "id one 5", "custom like");
            c.sendCommand("ask", null, new ResultReceiver(main) { @Override protected void onReceiveResult(int n, Bundle q) { log.add("answer " + n); } }); heard("answer 7");
            // the keys of a headset, and those that no view has taken
            c.dispatchMediaButtonEvent(new KeyEventBuilder().down(android.view.KeyEvent.KEYCODE_MEDIA_NEXT)); heard("next"); s.getSystemService(AudioManager.class).dispatchMediaKeyEvent(new KeyEventBuilder().down(android.view.KeyEvent.KEYCODE_MEDIA_PAUSE)); heard("pause");
            eq(c.getPlaybackInfo().getMaxVolume(), 15); eq(c.getPlaybackInfo().getPlaybackType(), MediaController.PlaybackInfo.PLAYBACK_TYPE_LOCAL); x.release(); heard("over"); t.play(); heard();
        });
        s.test("notification channels", () -> {
            NotificationManager m = s.getSystemService(NotificationManager.class);
            for (NotificationChannel c : m.getNotificationChannels()) m.deleteNotificationChannel(c.getId());
            for (NotificationChannelGroup g : m.getNotificationChannelGroups()) m.deleteNotificationChannelGroup(g.getId());
            eq(m.areNotificationsEnabled(), true); eq(m.getImportance() == NotificationManager.IMPORTANCE_NONE, false); eq(m.getNotificationChannel("one"), null); eq(m.getNotificationPolicy() != null, true);
            NotificationChannel a = new NotificationChannel("one", "One", NotificationManager.IMPORTANCE_HIGH); a.setGroup("group"); try { m.createNotificationChannel(a); eq(1, 2); } catch (IllegalArgumentException e) { }
            m.createNotificationChannelGroup(new NotificationChannelGroup("group", "Group")); a.enableVibration(true); a.setVibrationPattern(new long[] { 1, 2, 3 }); a.setDescription("one only"); m.createNotificationChannels(Arrays.asList(a, new NotificationChannel("two", "Two", NotificationManager.IMPORTANCE_LOW)));
            a.setDescription("other"); NotificationChannel b = m.getNotificationChannel("one"); eq(b.getName() + " " + b.getImportance() + " " + b.getDescription() + " " + b.getGroup() + " " + Arrays.toString(b.getVibrationPattern()), "One 4 one only group [1, 2, 3]");
            eq(m.getNotificationChannels().size(), 2); eq(m.getNotificationChannelGroup("group").getChannels().size(), 1); eq(m.getNotificationChannelGroups().get(0).getName(), "Group");
            // the name may change, and it may get quieter, never louder
            m.createNotificationChannel(new NotificationChannel("two", "Two again", NotificationManager.IMPORTANCE_HIGH)); eq(m.getNotificationChannel("two").getImportance(), 2); eq(m.getNotificationChannel("two").getName(), "Two again");
            m.deleteNotificationChannel("two"); eq(m.getNotificationChannel("two"), null); eq(m.getNotificationChannels().size(), 1); m.deleteNotificationChannelGroup("group"); eq(m.getNotificationChannels().size(), 0);
        });
        s.test("shortcuts", () -> {
            ShortcutManager m = s.getSystemService(ShortcutManager.class); int n = m.getMaxShortcutCountPerActivity(); eq(n >= 5, true); eq(m.getIconMaxWidth() > 0 && m.getIconMaxHeight() > 0, true); eq(m.isRateLimitingActive(), false);
            m.removeAllDynamicShortcuts(); List<ShortcutInfo> l = new ArrayList<>(); for (int i = 0; i < 3; i++) l.add(new ShortcutInfo.Builder(s, "p" + i).setShortLabel("Shortcut " + i).setRank(i).setIcon(Icon.createWithResource(s, android.R.drawable.ic_menu_add)).setIntent(new Intent(Intent.ACTION_VIEW, Uri.parse("https://example.test/" + i))).build());
            eq(m.setDynamicShortcuts(l), true); l = m.getDynamicShortcuts(); eq(l.size(), 3); eq(l.get(1).getId() + " " + l.get(1).getShortLabel() + " " + l.get(1).getActivity().getClassName(), "p1 Shortcut 1 " + Suite.class.getName());
            m.updateShortcuts(Arrays.asList(new ShortcutInfo.Builder(s, "p1").setShortLabel("Other").build())); eq(m.getDynamicShortcuts().get(1).getShortLabel(), "Other"); eq(m.getDynamicShortcuts().get(1).getIntent().getDataString(), "https://example.test/1");
            m.removeDynamicShortcuts(Arrays.asList("p0")); eq(m.getDynamicShortcuts().size(), 2); for (int i = 0; i < n + 2; i++) m.pushDynamicShortcut(new ShortcutInfo.Builder(s, "q" + i).setShortLabel("Q").setIntent(new Intent("a")).build()); eq(m.getDynamicShortcuts().size(), n); eq(m.getPinnedShortcuts().size(), 0); m.removeAllDynamicShortcuts();
        });
        s.test("SIM card and Wi-Fi", () -> {
            TelephonyManager t = s.getSystemService(TelephonyManager.class); eq(t.getSimState(), TelephonyManager.SIM_STATE_READY); eq(t.getSimCountryIso(), "id"); eq(SubscriptionManager.getDefaultSubscriptionId(), 1); eq(t.getNetworkCountryIso(), "id"); eq(t.getPhoneType(), TelephonyManager.PHONE_TYPE_GSM);
            // who may not read the state of the phone sees no card
            eq(s.getSystemService(SubscriptionManager.class).getActiveSubscriptionInfoList(), new ArrayList<>());
            WifiManager w = (WifiManager) s.getApplicationContext().getSystemService(Context.WIFI_SERVICE); eq(w.isWifiEnabled(), true); eq(w.getMaxSignalLevel(), 4); eq(w.calculateSignalLevel(-90) + " " + w.calculateSignalLevel(-60), "0 3");
            ConnectivityManager c = s.getSystemService(ConnectivityManager.class); eq(c.getRestrictBackgroundStatus(), ConnectivityManager.RESTRICT_BACKGROUND_STATUS_DISABLED); Network n = c.getActiveNetwork(); if (n == null) return;
            WifiInfo i = w.getConnectionInfo(); eq(i.getSSID(), WifiManager.UNKNOWN_SSID); eq(i.getRssi() > -60 && i.getLinkSpeed() > 100 && i.getIpAddress() == w.getDhcpInfo().ipAddress && i.getIpAddress() != 0, true);
            LinkProperties p = c.getLinkProperties(n); eq(p.getLinkAddresses().size(), 1); eq(p.getRoutes().size(), 2); eq(p.getLinkAddresses().get(0).getAddress().getHostAddress(), java.net.NetworkInterface.getByName("wlan0").getInterfaceAddresses().get(0).getAddress().getHostAddress());
        });
        s.test("traffic", () -> {
            int me = android.os.Process.myUid(); long in = TrafficStats.getUidRxBytes(me), out = TrafficStats.getUidTxBytes(me); eq(in >= 0 && out >= 0, true); eq(TrafficStats.getUidRxBytes(me + 1), -1L);
            try (java.net.ServerSocket l = new java.net.ServerSocket(0, 1, java.net.InetAddress.getLoopbackAddress())) {
                java.net.Socket a = new java.net.Socket(java.net.InetAddress.getLoopbackAddress(), l.getLocalPort()), b = l.accept(); a.getOutputStream().write(new byte[5000]); java.io.InputStream r = b.getInputStream(); byte[] d = new byte[5000]; int k = 0; while (k < 5000) k += r.read(d, k, 5000 - k); a.close(); b.close();
            } catch (java.io.IOException e) { return; }
            // sockets within the device may not be counted, but nothing goes back
            eq(TrafficStats.getUidRxBytes(me) >= in && TrafficStats.getTotalTxPackets() >= 0, true);
            android.app.usage.NetworkStatsManager m = s.getSystemService(android.app.usage.NetworkStatsManager.class); long now = System.currentTimeMillis(); eq(m.querySummaryForDevice(ConnectivityManager.TYPE_WIFI, "", now - 3600000, now).getRxBytes() >= in, true); eq(m.querySummaryForDevice(ConnectivityManager.TYPE_MOBILE, null, now - 3600000, now).getRxBytes(), 0L);
            android.app.usage.NetworkStats u = m.queryDetailsForUid(ConnectivityManager.TYPE_WIFI, "", now - 3600000, now, me); android.app.usage.NetworkStats.Bucket k = new android.app.usage.NetworkStats.Bucket(); while (u.hasNextBucket()) { u.getNextBucket(k); eq(k.getUid(), me); } u.close();
        });
        s.test("alarms", () -> {
            log.clear();
            AlarmManager m = s.getSystemService(AlarmManager.class); long t = SystemClock.elapsedRealtime();
            BroadcastReceiver r = new BroadcastReceiver() { @Override public void onReceive(Context c, Intent i) { log.add(i.getAction()); } }; IntentFilter f = new IntentFilter("sound"); f.addAction("again"); s.registerReceiver(r, f);
            PendingIntent a = PendingIntent.getBroadcast(s, 1, new Intent("sound"), 0), b = PendingIntent.getBroadcast(s, 2, new Intent("again"), 0);
            // the second takes the place of the first, and one that was called off does not come
            m.set(AlarmManager.ELAPSED_REALTIME, t + 400, a); m.setExact(AlarmManager.ELAPSED_REALTIME, t + 600, a); heard(); heard("sound"); m.setExact(AlarmManager.RTC_WAKEUP, System.currentTimeMillis() + 60, a); m.cancel(PendingIntent.getBroadcast(s, 1, new Intent("sound"), PendingIntent.FLAG_NO_CREATE)); Thread.sleep(100); heard();
            AlarmManager.OnAlarmListener l = () -> log.add("listener"); m.setExact(AlarmManager.ELAPSED_REALTIME, SystemClock.elapsedRealtime() + 30, "x", l, main); heard("listener"); m.setExact(AlarmManager.ELAPSED_REALTIME, SystemClock.elapsedRealtime() + 50, "x", l, main); m.cancel(l); Thread.sleep(80); heard();
            m.setRepeating(AlarmManager.ELAPSED_REALTIME, SystemClock.elapsedRealtime() + 20, 60, b); for (int i = 0; i < 3; i++) eq(log.poll(5, TimeUnit.SECONDS), "again"); m.cancel(b); Thread.sleep(100); log.clear(); Thread.sleep(150); heard();
            m.setAlarmClock(new AlarmManager.AlarmClockInfo(System.currentTimeMillis() + 3600000, null), a); eq(m.getNextAlarmClock() != null, true); m.cancel(a); eq(m.getNextAlarmClock(), null); s.unregisterReceiver(r);
        });
        s.test("settings of the device", () -> {
            ContentResolver r = s.getContentResolver();
            // everybody may read them, but writing is for those whom the user has allowed to
            eq(android.provider.Settings.System.canWrite(s), false); eq(android.provider.Settings.Global.getInt(r, "airplane_mode_on"), 0);
            try { android.provider.Settings.System.putInt(r, "screen_brightness", 9); eq(1, 2); } catch (SecurityException e) { } try { android.provider.Settings.Secure.putString(r, "android_id", "x"); eq(1, 2); } catch (SecurityException e) { }
            try { android.provider.Settings.System.getInt(r, "nothing"); eq(1, 2); } catch (android.provider.Settings.SettingNotFoundException e) { } eq(android.provider.Settings.System.getInt(r, "nothing", 5), 5);
            try (android.database.Cursor c = r.query(android.net.Uri.parse("content://settings/global"), new String[] { "value" }, "name=?", new String[] { "airplane_mode_on" }, null)) { eq(c.moveToFirst(), true); eq(c.getString(0), "0"); }
            // what an app of today may do, and what it has not been allowed
            android.app.AppOpsManager o = s.getSystemService(android.app.AppOpsManager.class); int u = android.os.Process.myUid(); String p = s.getPackageName();
            eq(o.unsafeCheckOpNoThrow("android:write_settings", u, p), android.app.AppOpsManager.MODE_DEFAULT); eq(o.unsafeCheckOpRawNoThrow("android:write_settings", u, p), android.app.AppOpsManager.MODE_DEFAULT); eq(o.unsafeCheckOpNoThrow("android:vibrate", u, p), 0);
            eq(android.os.Environment.isExternalStorageLegacy(), false); eq(o.unsafeCheckOpNoThrow("android:vibrate", 1, p), android.app.AppOpsManager.MODE_ERRORED);
        });
        s.test("pages of the settings", () -> {
            android.content.pm.PackageManager m = s.getPackageManager(); String p = s.getPackageName(); PowerManager w = s.getSystemService(PowerManager.class);
            for (String a : new String[] { "WIFI_SETTINGS", "APP_NOTIFICATION_SETTINGS", "VOICE_INPUT_SETTINGS" }) { Intent i = new Intent("android.settings." + a); eq(i.resolveActivity(m) != null, true); eq(m.queryIntentActivities(i, 0).size(), 1); eq(page(s, i), "9 0"); }
            // nobody can take a photo here, which an app hears before it asks and as the answer
            Intent photo = new Intent(android.provider.MediaStore.ACTION_IMAGE_CAPTURE); eq(photo.resolveActivity(m), null); eq(page(s, photo), "9 0");
            // later versions of Android have this one
            eq(new Intent("android.settings.APP_LOCALE_SETTINGS").resolveActivity(m), null); eq(m.isAutoRevokeWhitelisted(), true);
            Intent stay = new Intent("android.settings.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS", android.net.Uri.parse("package:" + p)), own = new Intent("android.intent.action.AUTO_REVOKE_PERMISSIONS", android.net.Uri.parse("package:" + p));
            eq(w.isIgnoringBatteryOptimizations(p), false); eq(page(s, stay, "Don't allow"), "9 0"); eq(w.isIgnoringBatteryOptimizations(p), false); eq(page(s, stay, "Allow"), "9 -1"); eq(w.isIgnoringBatteryOptimizations(p), true); eq(page(s, stay), "9 -1");
            eq(page(s, own, "*Always run in the background", "Done"), "9 0"); eq(w.isIgnoringBatteryOptimizations(p), false);
        });
        s.test("around the device", () -> {
            log.clear();
            PowerManager p = s.getSystemService(PowerManager.class); PowerManager.OnThermalStatusChangedListener h = n -> log.add("heat " + n); p.addThermalStatusListener(s.getMainExecutor(), h); heard("heat 0"); p.removeThermalStatusListener(h);
            UiModeManager u = s.getSystemService(UiModeManager.class); eq(u.getCurrentModeType(), 1); eq(u.getNightMode(), UiModeManager.MODE_NIGHT_NO); eq(s.getSystemService(android.app.usage.UsageStatsManager.class).getAppStandbyBucket(), 10);
            NsdManager n = s.getSystemService(NsdManager.class); NsdManager.DiscoveryListener d = new NsdManager.DiscoveryListener() {
                public void onStartDiscoveryFailed(String t, int e) { log.add("failed"); } public void onStopDiscoveryFailed(String t, int e) { log.add("failed"); } public void onDiscoveryStarted(String t) { log.add("started " + t); } public void onDiscoveryStopped(String t) { log.add("stopped"); } public void onServiceFound(NsdServiceInfo i) { } public void onServiceLost(NsdServiceInfo i) { } };
            n.discoverServices("_http._tcp", NsdManager.PROTOCOL_DNS_SD, d); heard("started _http._tcp"); n.stopServiceDiscovery(d); heard("stopped");
            android.accounts.Account a = new android.accounts.Account("x", "id.tinydroid.y"); eq(ContentResolver.getMasterSyncAutomatically(), true); eq(ContentResolver.getSyncAutomatically(a, "z"), false); ContentResolver.setIsSyncable(a, "z", 1); ContentResolver.setSyncAutomatically(a, "z", true); eq(ContentResolver.getSyncAutomatically(a, "z"), true); /* nobody could do it */ eq(ContentResolver.getIsSyncable(a, "z"), 0);
        });
    }
    private static class KeyEventBuilder { android.view.KeyEvent down(int k) { long t = SystemClock.uptimeMillis(); return new android.view.KeyEvent(t, t, android.view.KeyEvent.ACTION_DOWN, k, 0); } }
}

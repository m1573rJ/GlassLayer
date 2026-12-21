package com.drdisagree.glasslayer.xposed.systemui.oneui.player;

import android.content.BroadcastReceiver;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.hardware.display.DisplayManager;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.Display;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;


import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.WeakHashMap;


/**
 * Port of teamallgit/ColorOS-MusicPlayer-OneUI (MainHook): a ColorOS-style glass music card on the
 * One UI lock screen, fed by MediaSession, replacing the stock Now Bar media card. Runs through the
 * small XposedBridge/XposedHelpers shims in this package. Changes from upstream: SystemUI only (the
 * fingerprint icon is left alone), no iTunes artwork download, no Settings.System write to the
 * Now Bar music switch, defaults instead of the upstream settings app.
 */
public class GlassPlayer {

    // Blurs the cover for the fullscreen backdrop off the main thread.
    private static final java.util.concurrent.ExecutorService ART_POOL = java.util.concurrent.Executors.newSingleThreadExecutor();
    private static final String TAG = "ColorOSGlassPlayer";
    private static final String BIOMETRIC_PACKAGE = "com.samsung.android.biometrics.app.setting";
    private static final String TARGET_PACKAGE = "com.android.systemui";
    private static final String MODULE_PACKAGE = "com.drdisagree.glasslayer";
    private static final String ACTION_SETTINGS_CHANGED = "com.drdisagree.glasslayer.GLASS_PLAYER_SETTINGS";
    private static final String VIEW_TAG = "coloros_glass_music_card_overlay";
    private static final String WALLPAPER_TAG = "coloros_glass_fullscreen_art_overlay";
    private static final String WALLPAPER_SCRIM_TAG = "coloros_glass_fullscreen_art_scrim";
    private static final String ACTION_OVERLAY_STATE = "com.coloros.glassplayer.OVERLAY_STATE";
    private static final String EXTRA_HIDE_FP_UI = "hide_fp_ui";
    private static final String SYSUI_STATE_PREFS = "coloros_glass_sysui_state";
    private static final String KEY_NOW_BAR_MUSIC = "key_now_bar_servicebox_music";


    private GlassMusicCardView.GlassConfig currentConfig = new GlassMusicCardView.GlassConfig();
    private GlassMusicCardView overlayCard;
    private ImageView fullscreenArtView;
    private View fullscreenArtScrim;
    private FrameLayout hostShadeWindow;
    private Context sysUiContext;
    private MediaSessionManager mediaSessionManager;
    private MediaController trackedController;

    private Handler mainHandler;
    private MediaController.Callback mediaCallback;

    private volatile String currentTrackKey = null;
    private Bitmap lastAppliedWallpaperBitmap = null;
    private Bitmap cachedBlurredWallpaper = null;
    private int cachedBlurredRadius = -1;
    private volatile long wallpaperJobToken = 0L;
    private String lastLoggedWallpaperKey = null;

    private boolean isKeyguardShowing = true;
    private volatile int lastStatusBarState = -1;
    private volatile Object statusBarStateControllerObj = null;
    private volatile Object qsImplObj = null;
    private volatile Object quickSettingsControllerObj = null;
    private volatile Object lockscreenShadeControllerObj = null;
    private volatile Object secPanelSplitHelperObj = null;
    private volatile Object keyguardViewManagerObj = null;
    private boolean isDozing = false;
    private volatile float statusBarDozeAmount = 0f;
    private volatile boolean pluginAodDozing = false;
    private volatile boolean lifecycleSleeping = false;
    private volatile boolean isDisplayDozing = false;
    private volatile boolean isScreenOffState = false;
    private volatile float shadeDragDownFraction = 0f;
    private volatile float qsExpansionFraction = 0f;
    private volatile boolean qsExpandedFlag = false;
    private volatile float splitDraggedFraction = 0f;
    private volatile boolean isBouncerShowing = false;
    private boolean receiverRegistered = false;
    private boolean displayListenerRegistered = false;
    private DisplayManager.DisplayListener displayListener = null;
    private volatile boolean suppressNowBarMediaHook = false;
    private volatile boolean suppressFingerprintUiHook = false;
    private volatile boolean suppressChargingTextHook = false;
    private Boolean lastSentHideFpState = null;
    private Boolean lastSemHideFpState = null;
    private volatile Object cachedFingerprintManager = null;

    private final Set<View> hiddenNowBarViews = Collections.newSetFromMap(new WeakHashMap<>());
    private final Set<View> hiddenFpViews = Collections.newSetFromMap(new WeakHashMap<>());
    private final Set<View> hiddenFpVisibleViews = Collections.newSetFromMap(new WeakHashMap<>());
    private final Set<View> hiddenChargingViews = Collections.newSetFromMap(new WeakHashMap<>());
    private final Set<View> hiddenChargingVisibleViews = Collections.newSetFromMap(new WeakHashMap<>());
    private final Set<View> hookedNowBarRoots = Collections.newSetFromMap(new WeakHashMap<>());
    private final Set<Integer> fpUiViewIds = new HashSet<>();
    private final Set<Integer> chargingUiViewIds = new HashSet<>();

    private final Runnable delayedNowBarCheck = () -> {
        if (currentConfig.enabled && currentConfig.hideNowBarWhenPlaying) {
            updateStockNowBarVisibility(true);
        }
    };

    private final Runnable delayedFpHideCheck = () -> {
        if (suppressFingerprintUiHook) {
            reassertFingerprintSuppressionNow();
        }
    };

    private final Runnable delayedAodRecheck = () -> {
        refreshDisplaySleepState();
        updateCardVisibility();
    };

    private final Runnable progressTicker = new Runnable() {
        @Override
        public void run() {
            try {
                boolean wasSleep = isAodOrSleepingNow();
                refreshDisplaySleepState();
                boolean nowSleep = isAodOrSleepingNow();
                boolean visMismatch = overlayCard != null && currentConfig.enabled
                        && ((isDeviceOnKeyguard() && !(isScreenOffState && !isDisplayDozing && !isAodModeEnabled()) && hasValidSession(trackedController))
                            != (overlayCard.getVisibility() == View.VISIBLE));
                if (wasSleep != nowSleep || visMismatch) {
                    updateCardVisibility();
                }
                if (overlayCard != null && overlayCard.getVisibility() == View.VISIBLE && !nowSleep) {
                    updatePlaybackPositionTick();
                }
            } catch (Throwable ignored) {}
            if (mainHandler != null) {
                mainHandler.postDelayed(this, isAodOrSleepingNow() ? 2500L : 500L);
            }
        }
    };

    private Handler getMainHandler() {
        if (mainHandler == null) {
            Looper mainLooper = Looper.getMainLooper();
            if (mainLooper != null) {
                mainHandler = new Handler(mainLooper);
            }
        }
        return mainHandler;
    }

    private MediaController.Callback getMediaCallback() {
        if (mediaCallback == null) {
            mediaCallback = new MediaController.Callback() {
                @Override
                public void onPlaybackStateChanged(PlaybackState state) {
                    Handler h = getMainHandler();
                    if (h != null) h.post(() -> refreshMediaSessionState());
                }

                @Override
                public void onMetadataChanged(MediaMetadata metadata) {
                    Handler h = getMainHandler();
                    if (h != null) h.post(() -> refreshMediaSessionState());
                }

                @Override
                public void onSessionDestroyed() {
                    Handler h = getMainHandler();
                    if (h != null) h.post(() -> bindBestMediaController());
                }
            };
        }
        return mediaCallback;
    }

    /** Lock screen media card, behind the "Media" switch (read at SystemUI start). */
    public static int installAll() {
        if (!com.drdisagree.glasslayer.xposed.systemui.GlassConfig.INSTANCE.getMedia()) return 0;
        new GlassPlayer().handleSystemUi(com.drdisagree.glasslayer.xposed.hook.HookEnv.INSTANCE.getClassLoader());
        return XposedBridge.hooks;
    }

    private void handleSystemUi(final ClassLoader classLoader) {
        XposedBridge.log(TAG + ": Loaded into SystemUI (One UI 9.0)");
        reloadPrefsFromDisk();
        suppressNowBarMediaHook = currentConfig.enabled && currentConfig.hideNowBarWhenPlaying;

        XposedHelpers.findAndHookMethod(
                View.class,
                "onAttachedToWindow",
                new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        Object thiz = param.thisObject;
                        if (!(thiz instanceof FrameLayout)) return;
                        String clsName = thiz.getClass().getName();
                        if (clsName.endsWith("NotificationShadeWindowView")
                                || clsName.endsWith("SecNotificationShadeWindowView")) {
                            attachOverlayToPanel((FrameLayout) thiz);
                        }
                    }
                }
        );

        hookViewGuards();
        hookStatusBarState(classLoader);
        hookPanelAndBouncerState(classLoader);
    }

    private void hookViewGuards() {
        try {
            XposedHelpers.findAndHookMethod(View.class, "setVisibility", int.class, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    if (!(param.thisObject instanceof View)) return;
                    View v = (View) param.thisObject;
                    if (suppressNowBarMediaHook && isNowBarMediaView(v)) {
                        int req = (Integer) param.args[0];
                        if (req == View.VISIBLE) {
                            param.args[0] = View.INVISIBLE;
                        }
                        v.setAlpha(0f);
                        hiddenNowBarViews.add(v);
                        return;
                    }
                    if (suppressFingerprintUiHook && isFpUiView(v)) {
                        int req = (Integer) param.args[0];
                        if (req == View.VISIBLE) {
                            hiddenFpVisibleViews.add(v);
                            param.args[0] = View.INVISIBLE;
                        }
                        v.setAlpha(0f);
                        hiddenFpViews.add(v);
                        return;
                    }
                    if (suppressChargingTextHook && isChargingUiView(v)) {
                        int req = (Integer) param.args[0];
                        if (req == View.VISIBLE) {
                            hiddenChargingVisibleViews.add(v);
                            param.args[0] = View.INVISIBLE;
                        }
                        v.setAlpha(0f);
                        hiddenChargingViews.add(v);
                    }
                }
            });
            XposedHelpers.findAndHookMethod(View.class, "setAlpha", float.class, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    if (!(param.thisObject instanceof View)) return;
                    View v = (View) param.thisObject;
                    float req = (Float) param.args[0];
                    if (req <= 0f) return;
                    if (suppressNowBarMediaHook && isNowBarMediaView(v)) {
                        param.args[0] = 0f;
                        hiddenNowBarViews.add(v);
                    } else if (suppressFingerprintUiHook && isFpUiView(v)) {
                        param.args[0] = 0f;
                        hiddenFpViews.add(v);
                    } else if (suppressChargingTextHook && isChargingUiView(v)) {
                        param.args[0] = 0f;
                        hiddenChargingViews.add(v);
                    }
                }
            });
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": hookViewGuards error: " + t.getMessage());
        }
    }

    private void hookStatusBarState(ClassLoader cl) {
        String[] stateListeners = new String[]{
                "com.android.systemui.statusbar.StatusBarStateControllerImpl",
                "com.android.systemui.statusbar.SysuiStatusBarStateController"
        };
        for (String clsName : stateListeners) {
            try {
                Class<?> cls = XposedHelpers.findClassIfExists(clsName, cl);
                if (cls == null) continue;
                XposedBridge.hookAllMethods(cls, "setState", new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (param.thisObject != null) statusBarStateControllerObj = param.thisObject;
                        if (param.args.length > 0 && param.args[0] instanceof Integer) {
                            int state = (Integer) param.args[0];
                            lastStatusBarState = state;
                            isKeyguardShowing = (state == 1);
                            if (state == 1) {
                                shadeDragDownFraction = 0f;
                                splitDraggedFraction = 0f;
                                isBouncerShowing = false;
                                if (qsExpansionFraction <= 0.02f) {
                                    qsExpandedFlag = false;
                                }
                            }
                            Handler h = getMainHandler();
                            if (h != null) h.post(() -> updateCardVisibility());
                        }
                    }
                });
                for (String mName : new String[]{"setIsDozing"}) {
                    XposedBridge.hookAllMethods(cls, mName, new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            if (param.thisObject != null) statusBarStateControllerObj = param.thisObject;
                            if (param.args.length > 0 && param.args[0] instanceof Boolean) {
                                isDozing = (Boolean) param.args[0];
                                Handler h = getMainHandler();
                                if (h != null) h.post(() -> updateCardVisibility());
                            }
                        }
                    });
                }
                for (String mName : new String[]{"setDozeAmountInternal", "setDozeAmount"}) {
                    XposedBridge.hookAllMethods(cls, mName, new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            if (param.thisObject != null) statusBarStateControllerObj = param.thisObject;
                            if (param.args.length > 0 && param.args[0] instanceof Float) {
                                statusBarDozeAmount = (Float) param.args[0];
                                Handler h = getMainHandler();
                                if (h != null) h.post(() -> updateCardVisibility());
                            }
                        }
                    });
                }
            } catch (Throwable ignored) {}
        }

        try {
            Class<?> hostCls = XposedHelpers.findClassIfExists("com.android.systemui.statusbar.phone.DozeServiceHost", cl);
            if (hostCls != null) {
                XposedBridge.hookAllMethods(hostCls, "updateDozing", new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        boolean dozingNow = isDozing;
                        try {
                            Object sbs = XposedHelpers.getObjectField(param.thisObject, "mStatusBarStateController");
                            if (sbs != null) {
                                statusBarStateControllerObj = sbs;
                                dozingNow = (Boolean) XposedHelpers.callMethod(sbs, "isDozing");
                            }
                        } catch (Throwable t) {
                            try {
                                Object val = XposedHelpers.getObjectField(param.thisObject, "mDozingRequested");
                                if (val instanceof Boolean) dozingNow = (Boolean) val;
                            } catch (Throwable ignored) {}
                        }
                        isDozing = dozingNow;
                        Handler h = getMainHandler();
                        if (h != null) h.post(() -> updateCardVisibility());
                    }
                });
                XposedBridge.hookAllMethods(hostCls, "stopDozing", new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        isDozing = false;
                        statusBarDozeAmount = 0f;
                        Handler h = getMainHandler();
                        if (h != null) h.post(() -> updateCardVisibility());
                    }
                });
            }
        } catch (Throwable ignored) {}

        try {
            Class<?> pluginAodCls = XposedHelpers.findClassIfExists("com.android.systemui.doze.PluginAODManager", cl);
            if (pluginAodCls != null) {
                XposedBridge.hookAllMethods(pluginAodCls, "setIsDozing", new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        Boolean dozeArg = null;
                        if (param.args.length > 0 && param.args[0] instanceof Boolean) {
                            dozeArg = (Boolean) param.args[0];
                        } else if (param.args.length > 1 && param.args[1] instanceof Boolean) {
                            dozeArg = (Boolean) param.args[1];
                        }
                        if (dozeArg != null) {
                            pluginAodDozing = dozeArg;
                            isDozing = pluginAodDozing;
                            Handler h = getMainHandler();
                            if (h != null) h.post(() -> updateCardVisibility());
                        }
                    }
                });
            }
        } catch (Throwable ignored) {}
    }

    private void hookPanelAndBouncerState(ClassLoader cl) {
        try {
            Class<?> qsImplCls = XposedHelpers.findClassIfExists("com.android.systemui.qs.QSImpl", cl);
            if (qsImplCls != null) {
                XposedBridge.hookAllMethods(qsImplCls, "setQsExpansion", new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (param.thisObject != null) qsImplObj = param.thisObject;
                        if (param.args.length > 0 && param.args[0] instanceof Float) {
                            float prev = qsExpansionFraction;
                            float cur = (Float) param.args[0];
                            qsExpansionFraction = cur;
                            if (cur <= 0.02f) {
                                qsExpandedFlag = false;
                                shadeDragDownFraction = 0f;
                            }
                            if ((prev > 0.02f) != (cur > 0.02f)) {
                                Handler h = getMainHandler();
                                if (h != null) h.post(() -> updateCardVisibility());
                            }
                        }
                    }
                });
            }
        } catch (Throwable ignored) {}

        try {
            Class<?> qsCtrlCls = XposedHelpers.findClassIfExists("com.android.systemui.shade.QuickSettingsControllerImpl", cl);
            if (qsCtrlCls != null) {
                XposedBridge.hookAllMethods(qsCtrlCls, "setExpanded", new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (param.thisObject != null) quickSettingsControllerObj = param.thisObject;
                        if (param.args.length > 0 && param.args[0] instanceof Boolean) {
                            boolean expanded = (Boolean) param.args[0];
                            if (qsExpandedFlag != expanded) {
                                qsExpandedFlag = expanded;
                                Handler h = getMainHandler();
                                if (h != null) h.post(() -> updateCardVisibility());
                            }
                        }
                    }
                });
            }
        } catch (Throwable ignored) {}

        try {
            Class<?> lsShadeCls = XposedHelpers.findClassIfExists("com.android.systemui.statusbar.LockscreenShadeTransitionController", cl);
            if (lsShadeCls != null) {
                for (String mName : new String[]{
                        "setDragDownAmount$frameworks__base__packages__SystemUI__android_common__SystemUI_core",
                        "setDragDownAmount",
                        "transitionToShadeAmountCommon"
                }) {
                    XposedBridge.hookAllMethods(lsShadeCls, mName, new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            if (param.thisObject != null) lockscreenShadeControllerObj = param.thisObject;
                            float prev = shadeDragDownFraction;
                            float frac = 0f;
                            try {
                                frac = (Float) XposedHelpers.callMethod(param.thisObject, "getFractionToShade");
                            } catch (Throwable t) {
                                if (param.args.length > 0 && param.args[0] instanceof Float) {
                                    float v = (Float) param.args[0];
                                    frac = mName.startsWith("transition") ? v : (v > 4f ? 0.1f : 0f);
                                }
                            }
                            shadeDragDownFraction = Math.max(0f, frac);
                            if ((prev > 0.02f) != (shadeDragDownFraction > 0.02f)) {
                                Handler h = getMainHandler();
                                if (h != null) h.post(() -> updateCardVisibility());
                            }
                        }
                    });
                }
                XposedBridge.hookAllMethods(lsShadeCls, "goToLockedShade", new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (param.thisObject != null) lockscreenShadeControllerObj = param.thisObject;
                        Handler h = getMainHandler();
                        if (h != null) h.post(() -> updateCardVisibility());
                    }
                });
            }
        } catch (Throwable ignored) {}

        try {
            Class<?> splitCls = XposedHelpers.findClassIfExists("com.android.systemui.shade.SecPanelSplitHelper", cl);
            if (splitCls != null) {
                XposedBridge.hookAllMethods(splitCls, "setDraggedFraction", new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (param.thisObject != null) secPanelSplitHelperObj = param.thisObject;
                        if (param.args.length > 0 && param.args[0] instanceof Float) {
                            float prev = splitDraggedFraction;
                            float cur = (Float) param.args[0];
                            splitDraggedFraction = cur;
                            if ((prev > 0.02f) != (cur > 0.02f)) {
                                Handler h = getMainHandler();
                                if (h != null) h.post(() -> updateCardVisibility());
                            }
                        }
                    }
                });
                XposedBridge.hookAllMethods(splitCls, "slide", new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (param.thisObject != null) secPanelSplitHelperObj = param.thisObject;
                        try {
                            float prev = splitDraggedFraction;
                            Object val = XposedHelpers.getObjectField(param.thisObject, "draggedFraction");
                            float cur = (val instanceof Number) ? ((Number) val).floatValue() : 0f;
                            splitDraggedFraction = cur;
                            if ((prev > 0.02f) != (cur > 0.02f)) {
                                Handler h = getMainHandler();
                                if (h != null) h.post(() -> updateCardVisibility());
                            }
                        } catch (Throwable ignored) {}
                    }
                });
                for (String mName : new String[]{
                        "springBack", "updateState", "onStateChanged",
                        "onStatePostChange", "onPanelExpansionChanged", "slide$1"
                }) {
                    XposedBridge.hookAllMethods(splitCls, mName, new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            if (param.thisObject != null) secPanelSplitHelperObj = param.thisObject;
                            Handler h = getMainHandler();
                            if (h != null) {
                                h.post(() -> updateCardVisibility());
                                h.postDelayed(() -> updateCardVisibility(), 220L);
                            }
                        }
                    });
                }
            }
        } catch (Throwable ignored) {}

        for (String bouncerClsName : new String[]{
                "com.android.systemui.statusbar.phone.StatusBarKeyguardViewManager",
                "com.android.systemui.statusbar.phone.SecStatusBarKeyguardViewManager"
        }) {
            try {
                Class<?> bouncerCls = XposedHelpers.findClassIfExists(bouncerClsName, cl);
                if (bouncerCls == null) continue;
                XposedBridge.hookAllMethods(bouncerCls, "showPrimaryBouncer", new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (param.thisObject != null) keyguardViewManagerObj = param.thisObject;
                        isBouncerShowing = true;
                        Handler h = getMainHandler();
                        if (h != null) h.post(() -> updateCardVisibility());
                    }
                });
                for (String hideM : new String[]{"hideBouncer", "reset", "onFinishedGoingToSleep", "startPreHideAnimation"}) {
                    XposedBridge.hookAllMethods(bouncerCls, hideM, new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            if (param.thisObject != null) keyguardViewManagerObj = param.thisObject;
                            isBouncerShowing = false;
                            Handler h = getMainHandler();
                            if (h != null) h.post(() -> updateCardVisibility());
                        }
                    });
                }
            } catch (Throwable ignored) {}
        }
    }

    private void attachOverlayToPanel(final FrameLayout panel) {
        try {
            hostShadeWindow = panel;
            sysUiContext = panel.getContext();

            reloadPrefsFromDisk();
            Context appCtx = sysUiContext.getApplicationContext();
            Context regCtx = (appCtx != null) ? appCtx : sysUiContext;
            registerSettingsReceiverIfNeeded(regCtx);
            registerDisplayListenerIfNeeded(regCtx);
            refreshDisplaySleepState();

            ViewGroup artHost = findNotificationPanelOrFallback(panel);

            View existingCard = panel.findViewWithTag(VIEW_TAG);
            View existingArt = artHost.findViewWithTag(WALLPAPER_TAG);
            if (existingCard instanceof GlassMusicCardView && existingArt instanceof ImageView) {
                overlayCard = (GlassMusicCardView) existingCard;
                fullscreenArtView = (ImageView) existingArt;
                if (Build.VERSION.SDK_INT >= 31) fullscreenArtView.setRenderEffect(null);
                cachedBlurredWallpaper = null;
                cachedBlurredRadius = -1;
                startProgressTicker();
                bindBestMediaController();
                return;
            }
            if (existingCard != null && existingCard.getParent() instanceof ViewGroup) {
                ((ViewGroup) existingCard.getParent()).removeView(existingCard);
            }
            if (existingArt != null && existingArt.getParent() instanceof ViewGroup) {
                ((ViewGroup) existingArt.getParent()).removeView(existingArt);
            }

            fullscreenArtView = new ImageView(sysUiContext);
            fullscreenArtView.setTag(WALLPAPER_TAG);
            fullscreenArtView.setScaleType(ImageView.ScaleType.CENTER_CROP);
            fullscreenArtView.setVisibility(View.GONE);
            fullscreenArtView.setElevation(-1f);
            cachedBlurredWallpaper = null;
            cachedBlurredRadius = -1;
            FrameLayout.LayoutParams artLp = new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT
            );
            artHost.addView(fullscreenArtView, 0, artLp);

            fullscreenArtScrim = new View(sysUiContext);
            fullscreenArtScrim.setTag(WALLPAPER_SCRIM_TAG);
            fullscreenArtScrim.setClickable(false);
            fullscreenArtScrim.setFocusable(false);
            fullscreenArtScrim.setVisibility(View.GONE);
            fullscreenArtScrim.setElevation(-0.5f);
            GradientDrawable scrimDrawable = new GradientDrawable(
                    GradientDrawable.Orientation.TOP_BOTTOM,
                    new int[]{
                            Color.parseColor("#54000000"),
                            Color.parseColor("#0A000000"),
                            Color.parseColor("#0A000000"),
                            Color.parseColor("#4C000000")
                    }
            );
            fullscreenArtScrim.setBackground(scrimDrawable);
            artHost.addView(fullscreenArtScrim, 1, new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT
            ));

            // Main ColorOS Frosted Glass Music Card
            overlayCard = new GlassMusicCardView(sysUiContext, false);
            overlayCard.setTag(VIEW_TAG);
            overlayCard.applyConfig(currentConfig);
            overlayCard.setElevation(dp(sysUiContext, 24));
            overlayCard.setOutlineProvider(null);
            overlayCard.setVisibility(View.GONE);

            FrameLayout.LayoutParams cardLp = new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL
            );
            int sideMargin = dp(sysUiContext, Math.max(0, 16 - GlassMusicCardView.OUTER_SHADOW_PAD_DP));
            int bottomMargin = dp(sysUiContext, Math.max(0, currentConfig.bottomOffsetDp - GlassMusicCardView.OUTER_SHADOW_PAD_DP));
            cardLp.setMargins(sideMargin, 0, sideMargin, bottomMargin);

            panel.addView(overlayCard, cardLp);
            panel.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
                @Override
                public void onViewAttachedToWindow(View v) {}

                @Override
                public void onViewDetachedFromWindow(View v) {
                    cleanupDetachedPanel(panel, artHost);
                }
            });

            cacheFingerprintUiIds(panel);
            hookNowBarRootIfPresent();
            syncNowBarMusicSetting();
            initMediaSessionTracking(sysUiContext);
            startProgressTicker();

            XposedBridge.log(TAG + ": Attached ColorOS Glass Music Card to " + panel.getClass().getName()
                    + " (artHost=" + artHost.getClass().getSimpleName() + ")");
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": Failed to attach overlay: " + t.getMessage());
        }
    }

    private void startProgressTicker() {
        Handler h = getMainHandler();
        if (h != null) {
            h.removeCallbacks(progressTicker);
            h.post(progressTicker);
        }
    }

    private void cleanupDetachedPanel(FrameLayout detachedPanel, ViewGroup artHost) {
        if (hostShadeWindow != detachedPanel) return;
        try {
            Handler h = getMainHandler();
            if (h != null) {
                h.removeCallbacks(progressTicker);
                h.removeCallbacks(delayedNowBarCheck);
            }
            updateStockNowBarVisibility(false);
            updateFingerprintUiSuppression(false);
            if (overlayCard != null && overlayCard.getParent() instanceof ViewGroup) {
                ((ViewGroup) overlayCard.getParent()).removeView(overlayCard);
            }
            if (fullscreenArtView != null && fullscreenArtView.getParent() instanceof ViewGroup) {
                ((ViewGroup) fullscreenArtView.getParent()).removeView(fullscreenArtView);
            }
            if (fullscreenArtScrim != null && fullscreenArtScrim.getParent() instanceof ViewGroup) {
                ((ViewGroup) fullscreenArtScrim.getParent()).removeView(fullscreenArtScrim);
            }
            if (trackedController != null && mediaCallback != null) {
                try { trackedController.unregisterCallback(mediaCallback); } catch (Throwable ignored) {}
            }
            overlayCard = null;
            fullscreenArtView = null;
            fullscreenArtScrim = null;
            lastAppliedWallpaperBitmap = null;
            cachedBlurredWallpaper = null;
            cachedBlurredRadius = -1;
            hostShadeWindow = null;
        } catch (Throwable ignored) {}
    }

    private ViewGroup findNotificationPanelOrFallback(FrameLayout root) {
        try {
            int resId = root.getResources().getIdentifier("notification_panel", "id", TARGET_PACKAGE);
            if (resId != 0) {
                View found = root.findViewById(resId);
                if (found instanceof ViewGroup) {
                    return (ViewGroup) found;
                }
            }
            for (int i = 0; i < root.getChildCount(); i++) {
                View child = root.getChildAt(i);
                if (child instanceof ViewGroup && child.getClass().getName().endsWith("NotificationPanelView")) {
                    return (ViewGroup) child;
                }
            }
        } catch (Throwable ignored) {}
        return root;
    }

    private void initMediaSessionTracking(Context context) {
        try {
            mediaSessionManager = (MediaSessionManager) context.getSystemService(Context.MEDIA_SESSION_SERVICE);
            if (mediaSessionManager != null) {
                mediaSessionManager.addOnActiveSessionsChangedListener(
                        controllers -> {
                            Handler h = getMainHandler();
                            if (h != null) h.post(this::bindBestMediaController);
                        },
                        null,
                        getMainHandler()
                );
            }
            bindBestMediaController();
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": MediaSessionManager init error: " + t.getMessage());
        }
    }

    private void bindBestMediaController() {
        try {
            if (mediaSessionManager == null) return;
            List<MediaController> controllers = mediaSessionManager.getActiveSessions(null);
            MediaController chosen = null;

            if (controllers != null && !controllers.isEmpty()) {
                for (MediaController mc : controllers) {
                    PlaybackState ps = mc.getPlaybackState();
                    if (ps != null && ps.getState() == PlaybackState.STATE_PLAYING) {
                        chosen = mc;
                        break;
                    }
                }
                if (chosen == null) {
                    chosen = controllers.get(0);
                }
            }

            if (trackedController != chosen) {
                if (trackedController != null) {
                    try {
                        trackedController.unregisterCallback(getMediaCallback());
                    } catch (Throwable ignored) {}
                }
                trackedController = chosen;
                if (trackedController != null) {
                    try {
                        trackedController.registerCallback(getMediaCallback(), getMainHandler());
                    } catch (Throwable ignored) {}
                }
            }

            if (overlayCard != null) {
                overlayCard.activeController = trackedController;
            }
            refreshMediaSessionState();
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": bindBestMediaController error: " + t.getMessage());
        }
    }

    private void refreshMediaSessionState() {
        if (overlayCard == null) return;
        MediaController mc = trackedController;
        if (mc == null) {
            currentTrackKey = null;
            updateCardVisibility();
            return;
        }

        MediaMetadata meta = mc.getMetadata();
        PlaybackState ps = mc.getPlaybackState();

        String title = "Unknown Track";
        String artist = "";
        String album = "";
        Bitmap art = null;
        String artUri = null;
        long duration = 220_000L;

        if (meta != null) {
            CharSequence t = meta.getText(MediaMetadata.METADATA_KEY_TITLE);
            if (t != null && t.length() > 0) title = t.toString();

            CharSequence a = meta.getText(MediaMetadata.METADATA_KEY_ARTIST);
            if (a == null || a.length() == 0) {
                a = meta.getText(MediaMetadata.METADATA_KEY_ALBUM_ARTIST);
            }
            if (a != null) artist = a.toString();

            CharSequence alb = meta.getText(MediaMetadata.METADATA_KEY_ALBUM);
            if (alb != null) album = alb.toString();

            long d = meta.getLong(MediaMetadata.METADATA_KEY_DURATION);
            if (d > 0) duration = d;

            art = selectLargestBitmap(
                    meta.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART),
                    meta.getBitmap(MediaMetadata.METADATA_KEY_ART),
                    meta.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)
            );

            artUri = meta.getString(MediaMetadata.METADATA_KEY_ALBUM_ART_URI);
            if (artUri == null || artUri.isEmpty()) {
                artUri = meta.getString(MediaMetadata.METADATA_KEY_ART_URI);
            }
            if (artUri == null || artUri.isEmpty()) {
                artUri = meta.getString(MediaMetadata.METADATA_KEY_DISPLAY_ICON_URI);
            }
        }

        String pkg = mc.getPackageName() != null ? mc.getPackageName() : "";
        String trackKey = pkg + "|" + title + "|" + artist + "|" + (artUri != null ? artUri : "");
        currentTrackKey = trackKey;

        int state = (ps != null) ? ps.getState() : PlaybackState.STATE_NONE;
        boolean playing = (state == PlaybackState.STATE_PLAYING || state == PlaybackState.STATE_BUFFERING);
        long pos = computeCurrentPosition(ps, duration);

        overlayCard.updateMediaState(title, artist, art, playing, pos, duration);

        if (fullscreenArtView != null && art != null) {
            updateFullscreenWallpaperBitmap(art, trackKey);
        }

        updateCardVisibility();
    }

    private Bitmap selectLargestBitmap(Bitmap... candidates) {
        Bitmap best = null;
        int bestArea = 0;
        for (Bitmap b : candidates) {
            if (b != null && !b.isRecycled()) {
                int area = b.getWidth() * b.getHeight();
                if (area > bestArea) {
                    best = b;
                    bestArea = area;
                }
            }
        }
        return best;
    }

    private void updatePlaybackPositionTick() {
        if (overlayCard == null || trackedController == null) return;
        PlaybackState ps = trackedController.getPlaybackState();
        MediaMetadata meta = trackedController.getMetadata();
        if (ps == null) return;
        long duration = (meta != null) ? meta.getLong(MediaMetadata.METADATA_KEY_DURATION) : 220_000L;
        if (duration <= 0) duration = 220_000L;
        long pos = computeCurrentPosition(ps, duration);
        overlayCard.updateSeekProgress(pos, duration);
    }

    private long computeCurrentPosition(PlaybackState ps, long duration) {
        if (ps == null) return 0L;
        long pos = ps.getPosition();
        if (ps.getState() == PlaybackState.STATE_PLAYING) {
            long lastUpdate = ps.getLastPositionUpdateTime();
            if (lastUpdate > 0) {
                long elapsed = SystemClock.elapsedRealtime() - lastUpdate;
                float speed = ps.getPlaybackSpeed() > 0f ? ps.getPlaybackSpeed() : 1f;
                pos += (long) (elapsed * speed);
            }
        }
        return Math.max(0L, Math.min(duration, pos));
    }

    private boolean hasValidSession(MediaController mc) {
        if (mc == null) return false;
        PlaybackState ps = mc.getPlaybackState();
        if (ps == null) return false;
        int s = ps.getState();
        return s == PlaybackState.STATE_PLAYING
                || s == PlaybackState.STATE_PAUSED
                || s == PlaybackState.STATE_BUFFERING;
    }

    private void registerDisplayListenerIfNeeded(Context ctx) {
        if (displayListenerRegistered || ctx == null) return;
        try {
            DisplayManager dm = (DisplayManager) ctx.getSystemService(Context.DISPLAY_SERVICE);
            if (dm == null) return;
            displayListener = new DisplayManager.DisplayListener() {
                @Override
                public void onDisplayAdded(int displayId) {}

                @Override
                public void onDisplayRemoved(int displayId) {}

                @Override
                public void onDisplayChanged(int displayId) {
                    if (displayId != Display.DEFAULT_DISPLAY) return;
                    boolean changed = refreshDisplaySleepState();
                    if (changed) {
                        Handler h = getMainHandler();
                        if (h != null) h.post(() -> updateCardVisibility());
                    }
                }
            };
            dm.registerDisplayListener(displayListener, getMainHandler());
            displayListenerRegistered = true;
        } catch (Throwable ignored) {}
    }

    private boolean refreshDisplaySleepState() {
        boolean prevOff = isScreenOffState;
        boolean prevDispDoze = isDisplayDozing;
        boolean prevSleep = lifecycleSleeping;
        boolean prevDozing = isDozing;
        try {
            if (sysUiContext != null) {
                DisplayManager dm = (DisplayManager) sysUiContext.getSystemService(Context.DISPLAY_SERVICE);
                if (dm != null) {
                    Display d = dm.getDisplay(Display.DEFAULT_DISPLAY);
                    if (d != null) {
                        int st = d.getState();
                        isScreenOffState = (st == Display.STATE_OFF);
                        isDisplayDozing = (st == Display.STATE_DOZE
                                || st == Display.STATE_DOZE_SUSPEND
                                || st == Display.STATE_ON_SUSPEND);
                        if (st == Display.STATE_ON) {
                            lifecycleSleeping = false;
                        }
                    }
                }
                PowerManager pm = (PowerManager) sysUiContext.getSystemService(Context.POWER_SERVICE);
                if (pm != null) {
                    boolean interactive = pm.isInteractive();
                    if (!interactive) {
                        lifecycleSleeping = true;
                    } else if (!isDisplayDozing && !isScreenOffState) {
                        lifecycleSleeping = false;
                        // Ensure stale AOD/doze flags do not keep the card dimmed once interactive awake
                        boolean sbsDozing = false;
                        float sbsDozeAmt = 0f;
                        Object sbs = statusBarStateControllerObj;
                        if (sbs != null) {
                            try {
                                Object dVal = XposedHelpers.callMethod(sbs, "isDozing");
                                if (dVal instanceof Boolean) sbsDozing = (Boolean) dVal;
                            } catch (Throwable ignored) {}
                            try {
                                Object aVal = XposedHelpers.callMethod(sbs, "getDozeAmount");
                                if (aVal instanceof Number) sbsDozeAmt = ((Number) aVal).floatValue();
                            } catch (Throwable ignored) {}
                        }
                        if (!sbsDozing) {
                            isDozing = false;
                            pluginAodDozing = false;
                            if (sbsDozeAmt < 0.05f) {
                                statusBarDozeAmount = 0f;
                            }
                        }
                    }
                }
            }
        } catch (Throwable ignored) {}
        return prevOff != isScreenOffState
                || prevDispDoze != isDisplayDozing
                || prevSleep != lifecycleSleeping
                || prevDozing != isDozing;
    }

    private boolean isAodModeEnabled() {
        if (sysUiContext == null) return true;
        try {
            ContentResolver cr = sysUiContext.getContentResolver();
            int aod = Settings.System.getInt(cr, "aod_mode", 0);
            int doze = Settings.Secure.getInt(cr, "doze_always_on", 0);
            return aod != 0 || doze != 0;
        } catch (Throwable ignored) {
            return true;
        }
    }

    private boolean isAodOrSleepingNow() {
        return isDisplayDozing || isScreenOffState || isDozing || pluginAodDozing
                || lifecycleSleeping || statusBarDozeAmount > 0.05f;
    }

    private float computeEffectiveDozeAmount() {
        if (isDisplayDozing || isScreenOffState || isDozing || pluginAodDozing || lifecycleSleeping) {
            return 1f;
        }
        return Math.max(0f, Math.min(1f, statusBarDozeAmount));
    }

    private void applyAodDimming(float dozeFraction) {
        float clamped = Math.max(0f, Math.min(1f, dozeFraction));
        if (overlayCard != null) {
            overlayCard.setDozeAmount(clamped);
        }
        if (fullscreenArtView != null) {
            // Fade full-screen cover out to pure OLED black as AOD/sleep engages to protect panel lifespan
            fullscreenArtView.setAlpha(Math.max(0f, 1f - clamped * 1.15f));
        }
        if (fullscreenArtScrim != null) {
            fullscreenArtScrim.setAlpha(Math.max(0f, 1f - clamped * 1.15f));
        }
    }

    private void updateCardVisibility() {
        if (overlayCard == null) return;
        refreshDisplaySleepState();
        float effectiveDoze = computeEffectiveDozeAmount();
        boolean hideBecauseScreenOff = isScreenOffState && !isDisplayDozing && !isAodModeEnabled();
        boolean locked = isDeviceOnKeyguard();
        boolean hasSession = hasValidSession(trackedController);
        boolean show = currentConfig.enabled && locked && !hideBecauseScreenOff && hasSession;

        applyAodDimming(effectiveDoze);

        int targetVis = show ? View.VISIBLE : View.GONE;
        boolean becameVisible = show && overlayCard.getVisibility() != View.VISIBLE;
        overlayCard.setVisibility(targetVis);
        if (show) {
            overlayCard.bringToFront();
            if (becameVisible) {
                overlayCard.syncBackdropAlignment();
            }
        }

        boolean showWallpaper = show && currentConfig.fullscreenArt
                && lastAppliedWallpaperBitmap != null && effectiveDoze < 0.85f;
        if (fullscreenArtView != null) {
            fullscreenArtView.setVisibility(showWallpaper ? View.VISIBLE : View.GONE);
            if (fullscreenArtScrim != null) {
                fullscreenArtScrim.setVisibility(showWallpaper ? View.VISIBLE : View.GONE);
            }
        }

        boolean hideNowBar = currentConfig.enabled && currentConfig.hideNowBarWhenPlaying;
        boolean hideFpUi = currentConfig.enabled && currentConfig.hideFingerprintUi && locked && hasSession;
        boolean hideCharge = currentConfig.enabled && currentConfig.hideChargingText && locked && hasSession;
        suppressNowBarMediaHook = hideNowBar;
        suppressFingerprintUiHook = hideFpUi;
        suppressChargingTextHook = hideCharge;

        updateStockNowBarVisibility(hideNowBar);
        updateFingerprintUiSuppression(hideFpUi);
        updateChargingTextSuppression(hideCharge);
        syncSemUdfpsIconState(hideFpUi, becameVisible);
        notifyBiometricProcess(hideFpUi, becameVisible);

        Handler h = getMainHandler();
        if (h != null) {
            h.removeCallbacks(delayedNowBarCheck);
            if (hideNowBar) {
                h.postDelayed(delayedNowBarCheck, 250L);
            }
            h.removeCallbacks(delayedFpHideCheck);
            if (hideFpUi && becameVisible) {
                h.postDelayed(delayedFpHideCheck, 80L);
                h.postDelayed(delayedFpHideCheck, 260L);
            }
        }
    }

    // Upstream turned off the system "Now Bar music" switch; the stock card is only hidden here.
    private void syncNowBarMusicSetting() {}

    private void hookNowBarRootIfPresent() {
        if (hostShadeWindow == null) return;
        try {
            View root = findSystemViewByName("now_bar_rootview");
            if (!(root instanceof ViewGroup) || hookedNowBarRoots.contains(root)) return;
            hookedNowBarRoots.add(root);
            ViewGroup vg = (ViewGroup) root;
            vg.setOnHierarchyChangeListener(new ViewGroup.OnHierarchyChangeListener() {
                @Override
                public void onChildViewAdded(View parent, View child) {
                    if (suppressNowBarMediaHook) {
                        Handler h = getMainHandler();
                        if (h != null) h.post(() -> updateStockNowBarVisibility(true));
                    }
                }

                @Override
                public void onChildViewRemoved(View parent, View child) {}
            });
            vg.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
                if (suppressNowBarMediaHook) {
                    updateStockNowBarVisibility(true);
                }
            });
        } catch (Throwable ignored) {}
    }

    private void updateStockNowBarVisibility(boolean hideStockNowBar) {
        if (!hideStockNowBar) {
            for (View v : new ArrayList<>(hiddenNowBarViews)) {
                try {
                    v.setAlpha(1f);
                    v.setVisibility(View.VISIBLE);
                } catch (Throwable ignored) {}
            }
            hiddenNowBarViews.clear();
            return;
        }
        if (hostShadeWindow == null) return;
        try {
            hookNowBarRootIfPresent();
            View nowBarRoot = findSystemViewByName("now_bar_rootview");
            View scanRoot = (nowBarRoot != null) ? nowBarRoot : hostShadeWindow;

            List<View> mediaCards = new ArrayList<>();
            List<View> cardContainers = new ArrayList<>();
            boolean hasOtherVisibleCards = collectNowBarCards(scanRoot, mediaCards, cardContainers);

            for (View mediaCard : mediaCards) {
                setViewHiddenByModule(mediaCard, hiddenNowBarViews);
            }

            if (!mediaCards.isEmpty() && !hasOtherVisibleCards) {
                for (View container : cardContainers) {
                    setViewHiddenByModule(container, hiddenNowBarViews);
                }
            } else {
                for (View container : cardContainers) {
                    if (hiddenNowBarViews.remove(container)) {
                        container.setAlpha(1f);
                        container.setVisibility(View.VISIBLE);
                    }
                }
            }
        } catch (Throwable ignored) {}
    }

    private View findSystemViewByName(String idName) {
        if (hostShadeWindow == null) return null;
        try {
            int id = hostShadeWindow.getResources().getIdentifier(idName, "id", TARGET_PACKAGE);
            if (id != 0) {
                return hostShadeWindow.findViewById(id);
            }
        } catch (Throwable ignored) {}
        return null;
    }

    private boolean isProtectedShortcutOrContainer(View v) {
        if (v == null) return false;
        String entryName = safeResourceEntryName(v);
        if ("keyguard_bottom_shortcut_area".equals(entryName)
                || "left_shortcut_area".equals(entryName)
                || "right_shortcut_area".equals(entryName)
                || "now_bar_rootview".equals(entryName)
                || "now_bar_parent_container".equals(entryName)) {
            return true;
        }
        String clsName = v.getClass().getName();
        return clsName.contains("KeyguardSecBottomAreaView")
                || clsName.contains("ShortcutArea");
    }

    private boolean isNowBarMediaView(View node) {
        if (node == null || isProtectedShortcutOrContainer(node)) return false;
        String simpleName = node.getClass().getSimpleName();
        return simpleName.contains("NowBarMedia")
                || simpleName.contains("NowBarMusic")
                || simpleName.equals("MediaLightingView")
                || simpleName.equals("MediaMaskingFrameLayout");
    }

    private boolean collectNowBarCards(View node, List<View> mediaCardsOut, List<View> containersOut) {
        if (node == null) return false;
        boolean hasOtherVisible = false;
        String simpleName = node.getClass().getSimpleName();
        String entryName = safeResourceEntryName(node);

        if ("nowbar_card_container".equals(entryName) || "card_stack_container".equals(entryName)
                || simpleName.contains("NowBarCardStackView")) {
            containersOut.add(node);
        }

        if (isNowBarMediaView(node)) {
            mediaCardsOut.add(node);
            return false;
        }
        boolean looksLikeOtherCard = ("nowbar_item_root_view".equals(entryName))
                || (simpleName.contains("NowBar") && simpleName.contains("Card"));
        if (looksLikeOtherCard) {
            if (node.getVisibility() == View.VISIBLE && node.getAlpha() > 0f && !hiddenNowBarViews.contains(node)) {
                hasOtherVisible = true;
            }
        }
        if (node instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) node;
            for (int i = 0; i < vg.getChildCount(); i++) {
                if (collectNowBarCards(vg.getChildAt(i), mediaCardsOut, containersOut)) {
                    hasOtherVisible = true;
                }
            }
        }
        return hasOtherVisible;
    }

    private void cacheFingerprintUiIds(FrameLayout panel) {
        if (panel == null) return;
        try {
            for (String name : new String[]{
                    "keyguard_upper_fingerprint_indication",
                    "keyguard_fingerprint_guide_popup_stub",
                    "keyguard_fingerprint_guide_popup",
                    "auth_ripple"
            }) {
                int id = panel.getResources().getIdentifier(name, "id", TARGET_PACKAGE);
                if (id != 0) {
                    fpUiViewIds.add(id);
                }
            }
            for (String name : new String[]{
                    "keyguard_indication_text",
                    "keyguard_indication_text_bottom",
                    "keyguard_indication_area",
                    "keyguard_battery_charging",
                    "keyguard_charging_button"
            }) {
                int id = panel.getResources().getIdentifier(name, "id", TARGET_PACKAGE);
                if (id != 0) {
                    chargingUiViewIds.add(id);
                }
            }
        } catch (Throwable ignored) {}
    }

    private boolean isChargingUiView(View v) {
        if (v == null || isProtectedShortcutOrContainer(v)) return false;
        String entryName = safeResourceEntryName(v);
        if ("keyguard_upper_fingerprint_indication".equals(entryName)) {
            return false;
        }
        int id = v.getId();
        if (id != View.NO_ID && chargingUiViewIds.contains(id)) {
            return true;
        }
        if (entryName != null && (entryName.contains("keyguard_indication")
                || entryName.contains("charging")
                || entryName.contains("battery_info"))) {
            return true;
        }
        String clsName = v.getClass().getName();
        return clsName.contains("KeyguardIndicationTextView");
    }

    private void updateChargingTextSuppression(boolean hideCharging) {
        if (!hideCharging) {
            for (View v : new ArrayList<>(hiddenChargingViews)) {
                try {
                    v.setAlpha(1f);
                    if (hiddenChargingVisibleViews.contains(v)) {
                        v.setVisibility(View.VISIBLE);
                    }
                } catch (Throwable ignored) {}
            }
            hiddenChargingViews.clear();
            hiddenChargingVisibleViews.clear();
            return;
        }
        if (hostShadeWindow == null) return;
        try {
            collectAndHideChargingViews(hostShadeWindow);
        } catch (Throwable ignored) {}
    }

    private void collectAndHideChargingViews(View node) {
        if (node == null) return;
        if (isChargingUiView(node)) {
            if (node.getVisibility() == View.VISIBLE) {
                hiddenChargingVisibleViews.add(node);
                node.setVisibility(View.INVISIBLE);
            }
            node.setAlpha(0f);
            hiddenChargingViews.add(node);
        }
        if (node instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) node;
            for (int i = 0; i < vg.getChildCount(); i++) {
                collectAndHideChargingViews(vg.getChildAt(i));
            }
        }
    }

    private boolean isFpUiView(View v) {
        if (v == null || isProtectedShortcutOrContainer(v)) return false;
        int id = v.getId();
        if (id != View.NO_ID && fpUiViewIds.contains(id)) {
            return true;
        }
        String entryName = safeResourceEntryName(v);
        return entryName != null && (entryName.contains("fingerprint_guide_popup")
                || "keyguard_upper_fingerprint_indication".equals(entryName));
    }

    private void updateFingerprintUiSuppression(boolean hideFp) {
        if (!hideFp) {
            for (View v : new ArrayList<>(hiddenFpViews)) {
                try {
                    v.setAlpha(1f);
                    if (hiddenFpVisibleViews.contains(v)) {
                        v.setVisibility(View.VISIBLE);
                    }
                } catch (Throwable ignored) {}
            }
            hiddenFpViews.clear();
            hiddenFpVisibleViews.clear();
            return;
        }
        if (hostShadeWindow == null) return;
        try {
            collectAndHideFpViews(hostShadeWindow);
        } catch (Throwable ignored) {}
    }

    private void collectAndHideFpViews(View node) {
        if (node == null) return;
        if (isFpUiView(node)) {
            if (node.getVisibility() == View.VISIBLE) {
                hiddenFpVisibleViews.add(node);
                node.setVisibility(View.INVISIBLE);
            }
            node.setAlpha(0f);
            hiddenFpViews.add(node);
        }
        if (node instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) node;
            for (int i = 0; i < vg.getChildCount(); i++) {
                collectAndHideFpViews(vg.getChildAt(i));
            }
        }
    }

    private Object resolveFingerprintManager() {
        if (cachedFingerprintManager != null) return cachedFingerprintManager;
        if (sysUiContext != null) {
            try {
                Object svc = sysUiContext.getSystemService("fingerprint");
                if (svc != null) {
                    cachedFingerprintManager = svc;
                }
            } catch (Throwable ignored) {}
        }
        return cachedFingerprintManager;
    }

    private void callSemHideUdfpsIcon(Object fpm) {
        if (fpm == null) return;
        try {
            XposedHelpers.callMethod(fpm, "semHideUdfpsIcon");
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": semHideUdfpsIcon error: " + t.getMessage());
        }
    }

    private void callSemShowUdfpsIcon(Object fpm) {
        if (fpm == null) return;
        try {
            XposedHelpers.callMethod(fpm, "semShowUdfpsIcon");
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": semShowUdfpsIcon error: " + t.getMessage());
        }
    }

    private void syncSemUdfpsIconState(boolean hideFp, boolean force) {
        if (!force && lastSemHideFpState != null && lastSemHideFpState == hideFp) {
            return;
        }
        Object fpm = resolveFingerprintManager();
        if (fpm == null) return;
        if (hideFp) {
            lastSemHideFpState = Boolean.TRUE;
            callSemHideUdfpsIcon(fpm);
        } else if (lastSemHideFpState == Boolean.TRUE || force) {
            lastSemHideFpState = Boolean.FALSE;
            callSemShowUdfpsIcon(fpm);
        }
    }

    private void reassertFingerprintSuppressionNow() {
        boolean hideFpUi = currentConfig.enabled
                && currentConfig.hideFingerprintUi
                && isDeviceOnKeyguard()
                && hasValidSession(trackedController);
        suppressFingerprintUiHook = hideFpUi;
        updateFingerprintUiSuppression(hideFpUi);
        syncSemUdfpsIconState(hideFpUi, hideFpUi);
        notifyBiometricProcess(hideFpUi, hideFpUi);
    }

    private void updateFullscreenWallpaperBitmap(final Bitmap rawArt, final String trackKey) {
        if (fullscreenArtView == null || rawArt == null || rawArt.isRecycled()) return;
        if (Build.VERSION.SDK_INT >= 31) {
            try { fullscreenArtView.setRenderEffect(null); } catch (Throwable ignored) {}
        }

        final int blurVal = Math.max(0, Math.min(80, currentConfig.bgArtBlur));
        if (trackKey != null && !trackKey.equals(lastLoggedWallpaperKey)) {
            lastLoggedWallpaperKey = trackKey;
            final ImageView targetView = fullscreenArtView;
            targetView.post(() -> {
                try {
                    Object parentObj = targetView.getParent();
                    String hostDims = (parentObj instanceof View)
                            ? ((View) parentObj).getWidth() + "x" + ((View) parentObj).getHeight()
                            : "null";
                    XposedBridge.log(TAG + ": Wallpaper layout view="
                            + targetView.getWidth() + "x" + targetView.getHeight()
                            + " y=" + targetView.getTop()
                            + " host=" + hostDims
                            + " art=" + rawArt.getWidth() + "x" + rawArt.getHeight()
                            + " cfg=" + rawArt.getConfig()
                            + " blur=" + blurVal);
                } catch (Throwable ignored) {}
            });
        }

        if (blurVal <= 0) {
            wallpaperJobToken++;
            lastAppliedWallpaperBitmap = rawArt;
            cachedBlurredWallpaper = null;
            cachedBlurredRadius = 0;
            fullscreenArtView.setImageBitmap(rawArt);
            return;
        }

        if (lastAppliedWallpaperBitmap == rawArt && cachedBlurredRadius == blurVal && cachedBlurredWallpaper != null) {
            fullscreenArtView.setImageBitmap(cachedBlurredWallpaper);
            return;
        }

        boolean sameSourceArt = (lastAppliedWallpaperBitmap == rawArt);
        lastAppliedWallpaperBitmap = rawArt;
        if (!sameSourceArt && fullscreenArtView.getDrawable() == null) {
            fullscreenArtView.setImageBitmap(rawArt);
        }

        final long jobToken = ++wallpaperJobToken;
        ART_POOL.execute(() -> {
            Bitmap blurred = createBlurredCoverBitmap(rawArt, blurVal);
            if (blurred == null) return;
            Handler h = getMainHandler();
            if (h != null) {
                h.post(() -> {
                    if (jobToken != wallpaperJobToken || fullscreenArtView == null) {
                        return;
                    }
                    cachedBlurredWallpaper = blurred;
                    cachedBlurredRadius = blurVal;
                    fullscreenArtView.setImageBitmap(blurred);
                });
            }
        });
    }

    private Bitmap createBlurredCoverBitmap(Bitmap src, int blurVal) {
        if (src == null || src.isRecycled()) return null;
        Bitmap readable = src;
        Bitmap hwCopy = null;
        Bitmap scaled = null;
        try {
            if (Build.VERSION.SDK_INT >= 26 && src.getConfig() == Bitmap.Config.HARDWARE) {
                hwCopy = src.copy(Bitmap.Config.ARGB_8888, false);
                if (hwCopy == null) return null;
                readable = hwCopy;
            } else if (src.getConfig() != Bitmap.Config.ARGB_8888) {
                hwCopy = src.copy(Bitmap.Config.ARGB_8888, false);
                if (hwCopy == null) return null;
                readable = hwCopy;
            }

            int sw = readable.getWidth();
            int sh = readable.getHeight();
            if (sw <= 0 || sh <= 0) return null;

            final int targetMax = 280;
            int tw;
            int th;
            if (sw >= sh) {
                tw = Math.min(sw, targetMax);
                th = Math.max(1, Math.round(sh * ((float) tw / (float) sw)));
            } else {
                th = Math.min(sh, targetMax);
                tw = Math.max(1, Math.round(sw * ((float) th / (float) sh)));
            }

            scaled = Bitmap.createScaledBitmap(readable, tw, th, true);
            Bitmap work = (scaled != src && scaled.getConfig() == Bitmap.Config.ARGB_8888 && scaled.isMutable())
                    ? scaled
                    : scaled.copy(Bitmap.Config.ARGB_8888, true);
            if (work != scaled && scaled != src && scaled != readable) {
                scaled.recycle();
            }
            scaled = null;
            if (work == null) return null;

            int radius = Math.max(1, Math.min(36, Math.round(blurVal * 0.34f)));
            int len = tw * th;
            int[] pixels = new int[len];
            int[] scratch = new int[len];
            work.getPixels(pixels, 0, tw, 0, 0, tw, th);

            for (int pass = 0; pass < 3; pass++) {
                boxBlurHorizontal(pixels, scratch, tw, th, radius);
                boxBlurVertical(scratch, pixels, tw, th, radius);
            }

            // Gentle 1.10x saturation preservation + full opaque alpha so blurred cover stays vibrant
            for (int i = 0; i < len; i++) {
                int c = pixels[i];
                int r = (c >> 16) & 0xFF;
                int g = (c >> 8) & 0xFF;
                int b = c & 0xFF;
                int luma = (77 * r + 150 * g + 29 * b) >> 8;
                int sr = Math.max(0, Math.min(255, luma + (((r - luma) * 11) / 10)));
                int sg = Math.max(0, Math.min(255, luma + (((g - luma) * 11) / 10)));
                int sb = Math.max(0, Math.min(255, luma + (((b - luma) * 11) / 10)));
                pixels[i] = 0xFF000000 | (sr << 16) | (sg << 8) | sb;
            }

            work.setPixels(pixels, 0, tw, 0, 0, tw, th);
            return work;
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": createBlurredCoverBitmap error: " + t.getMessage());
            return null;
        } finally {
            if (hwCopy != null && !hwCopy.isRecycled()) {
                hwCopy.recycle();
            }
            if (scaled != null && !scaled.isRecycled() && scaled != hwCopy) {
                // Only reached if exception happened before copy/return
                try { scaled.recycle(); } catch (Throwable ignored) {}
            }
        }
    }

    private void boxBlurHorizontal(int[] src, int[] dst, int w, int h, int radius) {
        int div = 2 * radius + 1;
        int halfDiv = div >> 1;
        for (int y = 0; y < h; y++) {
            int row = y * w;
            int first = src[row];
            int rSum = ((first >> 16) & 0xFF) * (radius + 1);
            int gSum = ((first >> 8) & 0xFF) * (radius + 1);
            int bSum = (first & 0xFF) * (radius + 1);
            for (int i = 1; i <= radius; i++) {
                int p = src[row + Math.min(i, w - 1)];
                rSum += (p >> 16) & 0xFF;
                gSum += (p >> 8) & 0xFF;
                bSum += p & 0xFF;
            }
            for (int x = 0; x < w; x++) {
                int r = (rSum + halfDiv) / div;
                int g = (gSum + halfDiv) / div;
                int b = (bSum + halfDiv) / div;
                dst[row + x] = 0xFF000000 | (r << 16) | (g << 8) | b;

                int pIn = src[row + Math.min(x + radius + 1, w - 1)];
                int pOut = src[row + Math.max(x - radius, 0)];
                rSum += ((pIn >> 16) & 0xFF) - ((pOut >> 16) & 0xFF);
                gSum += ((pIn >> 8) & 0xFF) - ((pOut >> 8) & 0xFF);
                bSum += (pIn & 0xFF) - (pOut & 0xFF);
            }
        }
    }

    private void boxBlurVertical(int[] src, int[] dst, int w, int h, int radius) {
        int div = 2 * radius + 1;
        int halfDiv = div >> 1;
        for (int x = 0; x < w; x++) {
            int first = src[x];
            int rSum = ((first >> 16) & 0xFF) * (radius + 1);
            int gSum = ((first >> 8) & 0xFF) * (radius + 1);
            int bSum = (first & 0xFF) * (radius + 1);
            for (int i = 1; i <= radius; i++) {
                int p = src[Math.min(i, h - 1) * w + x];
                rSum += (p >> 16) & 0xFF;
                gSum += (p >> 8) & 0xFF;
                bSum += p & 0xFF;
            }
            for (int y = 0; y < h; y++) {
                int r = (rSum + halfDiv) / div;
                int g = (gSum + halfDiv) / div;
                int b = (bSum + halfDiv) / div;
                dst[y * w + x] = 0xFF000000 | (r << 16) | (g << 8) | b;

                int pIn = src[Math.min(y + radius + 1, h - 1) * w + x];
                int pOut = src[Math.max(y - radius, 0) * w + x];
                rSum += ((pIn >> 16) & 0xFF) - ((pOut >> 16) & 0xFF);
                gSum += ((pIn >> 8) & 0xFF) - ((pOut >> 8) & 0xFF);
                bSum += (pIn & 0xFF) - (pOut & 0xFF);
            }
        }
    }

    private String safeResourceEntryName(View v) {
        if (v == null) return null;
        int id = v.getId();
        if (id == View.NO_ID || id == 0) return null;
        try {
            return v.getResources().getResourceEntryName(id);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private void setViewHiddenByModule(View v, Set<View> tracker) {
        if (v == null) return;
        v.setAlpha(0f);
        v.setVisibility(View.INVISIBLE);
        tracker.add(v);
    }

    private void notifyBiometricProcess(boolean hideFpUi, boolean force) {
        if (sysUiContext == null) return;
        if (!force && lastSentHideFpState != null && lastSentHideFpState == hideFpUi) return;
        lastSentHideFpState = hideFpUi;
        try {
            Intent intent = new Intent(ACTION_OVERLAY_STATE);
            intent.setPackage(BIOMETRIC_PACKAGE);
            intent.putExtra(EXTRA_HIDE_FP_UI, hideFpUi);
            sysUiContext.sendBroadcast(intent);
        } catch (Throwable ignored) {}
    }

    private boolean isPanelShadeOrBouncerOpen() {
        // Query live controller state first so stale transition latches cannot lock the card hidden
        if (qsImplObj != null) {
            try {
                Object val = XposedHelpers.getObjectField(qsImplObj, "mLastQSExpansion");
                if (val instanceof Number) {
                    qsExpansionFraction = ((Number) val).floatValue();
                    if (qsExpansionFraction <= 0.02f) {
                        qsExpandedFlag = false;
                    }
                }
            } catch (Throwable ignored) {}
        }
        if (lockscreenShadeControllerObj != null) {
            try {
                Object val = XposedHelpers.callMethod(lockscreenShadeControllerObj, "getFractionToShade");
                if (val instanceof Number) {
                    shadeDragDownFraction = Math.max(0f, ((Number) val).floatValue());
                }
            } catch (Throwable ignored) {}
        }
        if (secPanelSplitHelperObj != null) {
            try {
                Object val = XposedHelpers.getObjectField(secPanelSplitHelperObj, "draggedFraction");
                if (val instanceof Number) {
                    splitDraggedFraction = Math.max(0f, ((Number) val).floatValue());
                }
            } catch (Throwable ignored) {}
        }
        boolean qsExpandedLive = qsExpandedFlag;
        if (quickSettingsControllerObj != null) {
            try {
                Object val = XposedHelpers.callMethod(quickSettingsControllerObj, "getExpanded");
                if (val instanceof Boolean) {
                    qsExpandedLive = (Boolean) val;
                    qsExpandedFlag = qsExpandedLive;
                }
            } catch (Throwable ignored) {}
        }
        if (qsImplObj != null && qsExpansionFraction <= 0.02f) {
            qsExpandedLive = false;
            qsExpandedFlag = false;
        }
        if (shadeDragDownFraction > 0.02f
                || qsExpansionFraction > 0.02f
                || qsExpandedLive) {
            return true;
        }
        boolean bouncerLive = isBouncerShowing;
        if (hostShadeWindow != null) {
            View bouncer = findSystemViewByName("keyguard_bouncer_container");
            if (bouncer != null) {
                boolean bouncerVis = bouncer.getVisibility() == View.VISIBLE && bouncer.getAlpha() > 0f;
                if (bouncerVis) return true;
                bouncerLive = false;
                isBouncerShowing = false;
            }
        }
        if (keyguardViewManagerObj != null) {
            for (String mName : new String[]{"isBouncerShowing", "primaryBouncerIsShowing"}) {
                try {
                    Object val = XposedHelpers.callMethod(keyguardViewManagerObj, mName);
                    if (val instanceof Boolean) {
                        bouncerLive = (Boolean) val;
                        isBouncerShowing = bouncerLive;
                        break;
                    }
                } catch (Throwable ignored) {}
            }
        }
        return bouncerLive;
    }

    private boolean isDeviceOnKeyguard() {
        if (statusBarStateControllerObj != null) {
            try {
                Object st = XposedHelpers.callMethod(statusBarStateControllerObj, "getState");
                if (st instanceof Integer) {
                    lastStatusBarState = (Integer) st;
                }
            } catch (Throwable ignored) {}
        }
        if (lastStatusBarState != -1) {
            // In SHADE (0) or SHADE_LOCKED (2 - Quick Panel / Control Center / Notification Center), never show over shade
            if (lastStatusBarState != 1) {
                return false;
            }
            return !isPanelShadeOrBouncerOpen();
        }
        if (isKeyguardShowing) {
            return !isPanelShadeOrBouncerOpen();
        }
        if (sysUiContext != null) {
            try {
                android.app.KeyguardManager km =
                        (android.app.KeyguardManager) sysUiContext.getSystemService(Context.KEYGUARD_SERVICE);
                if (km != null && km.isKeyguardLocked()) {
                    return !isPanelShadeOrBouncerOpen();
                }
            } catch (Throwable ignored) {}
        }
        return false;
    }

    private void applyLiveConfigUpdate(GlassMusicCardView.GlassConfig cfg) {
        this.currentConfig = cfg;
        if (overlayCard != null && sysUiContext != null) {
            overlayCard.applyConfig(cfg);
            ViewGroup.LayoutParams lp = overlayCard.getLayoutParams();
            if (lp instanceof FrameLayout.LayoutParams) {
                FrameLayout.LayoutParams flp = (FrameLayout.LayoutParams) lp;
                int side = dp(sysUiContext, Math.max(0, 16 - GlassMusicCardView.OUTER_SHADOW_PAD_DP));
                int bottom = dp(sysUiContext, Math.max(0, cfg.bottomOffsetDp - GlassMusicCardView.OUTER_SHADOW_PAD_DP));
                flp.setMargins(side, 0, side, bottom);
                overlayCard.setLayoutParams(flp);
            }
        }
        syncNowBarMusicSetting();
        refreshMediaSessionState();
    }

    private void reloadPrefsFromDisk() {
        GlassMusicCardView.GlassConfig c = new GlassMusicCardView.GlassConfig();
        c.hideFingerprintUi = false;
        c.hideChargingText = false;
        // Keep the user's lock screen wallpaper; the cover only shows inside the card.
        c.fullscreenArt = false;
        currentConfig = c;
    }

    private void registerSettingsReceiverIfNeeded(Context context) {
        if (receiverRegistered || context == null) return;
        try {
            IntentFilter filter = new IntentFilter();
            filter.addAction(ACTION_SETTINGS_CHANGED);
            filter.addAction(Intent.ACTION_SCREEN_OFF);
            filter.addAction(Intent.ACTION_SCREEN_ON);
            filter.addAction(Intent.ACTION_USER_PRESENT);
            BroadcastReceiver receiver = new BroadcastReceiver() {
                @Override
                public void onReceive(Context ctx, Intent intent) {
                    if (intent == null) return;
                    String action = intent.getAction();
                    if (ACTION_SETTINGS_CHANGED.equals(action)) {
                        GlassMusicCardView.GlassConfig updated =
                                GlassMusicCardView.GlassConfig.fromIntent(intent, currentConfig);
                        Handler h = getMainHandler();
                        if (h != null) h.post(() -> applyLiveConfigUpdate(updated));
                    } else if (Intent.ACTION_SCREEN_OFF.equals(action)) {
                        lifecycleSleeping = true;
                        shadeDragDownFraction = 0f;
                        splitDraggedFraction = 0f;
                        isBouncerShowing = false;
                        Handler h = getMainHandler();
                        if (h != null) {
                            h.post(() -> {
                                refreshDisplaySleepState();
                                updateCardVisibility();
                                h.removeCallbacks(delayedAodRecheck);
                                h.postDelayed(delayedAodRecheck, 180L);
                                h.postDelayed(delayedAodRecheck, 450L);
                            });
                        }
                    } else if (Intent.ACTION_SCREEN_ON.equals(action) || Intent.ACTION_USER_PRESENT.equals(action)) {
                        final boolean isWake = Intent.ACTION_SCREEN_ON.equals(action);
                        Handler h = getMainHandler();
                        if (h != null) {
                            h.post(() -> {
                                if (isWake) {
                                    lifecycleSleeping = false;
                                    isScreenOffState = false;
                                    isDisplayDozing = false;
                                    isDozing = false;
                                    pluginAodDozing = false;
                                    statusBarDozeAmount = 0f;
                                    shadeDragDownFraction = 0f;
                                    splitDraggedFraction = 0f;
                                    isBouncerShowing = false;
                                }
                                refreshDisplaySleepState();
                                syncNowBarMusicSetting();
                                bindBestMediaController();
                                updateCardVisibility();
                                reassertFingerprintSuppressionNow();
                                if (isWake) {
                                    h.removeCallbacks(delayedAodRecheck);
                                    h.postDelayed(delayedAodRecheck, 150L);
                                    if (suppressFingerprintUiHook) {
                                        h.removeCallbacks(delayedFpHideCheck);
                                        h.postDelayed(delayedFpHideCheck, 80L);
                                        h.postDelayed(delayedFpHideCheck, 260L);
                                    }
                                }
                            });
                        }
                    }
                }
            };
            if (Build.VERSION.SDK_INT >= 33) {
                context.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED);
            } else {
                context.registerReceiver(receiver, filter);
            }
            receiverRegistered = true;
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": BroadcastReceiver registration error: " + t.getMessage());
        }
    }

    private int dp(Context ctx, int v) {
        return (int) (v * ctx.getResources().getDisplayMetrics().density);
    }
}

package com.drdisagree.glasslayer.xposed.systemui.oneui.player;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.RenderEffect;
import android.graphics.RuntimeShader;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.media.session.MediaController;
import android.media.session.PlaybackState;
import android.os.Build;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.transition.AutoTransition;
import android.transition.TransitionManager;
import android.view.ViewGroup;
import android.view.animation.PathInterpolator;

public class GlassMusicCardView extends FrameLayout {

    /**
     * Unclipped outer halo padding (in dp) reserved around the inner glass card so 3D ambient
     * drop shadows never clip inside NotificationShadeWindowView or SettingsActivity.
     */
    public static final int OUTER_SHADOW_PAD_DP = 10;

    private static final String LIQUID_GLASS_AGSL =
            "uniform shader content;\n"
            + "uniform float2 iResolution;\n"
            + "uniform float cornerRadius;\n"
            + "uniform float bevelPx;\n"
            + "uniform float glassOpacity;\n"
            + "uniform float rimStrength;\n"
            + "uniform float artLuminance;\n"
            + "half4 main(float2 fragCoord) {\n"
            + "    float2 halfSize = max(iResolution * 0.5, float2(1.0));\n"
            + "    float r = clamp(cornerRadius, 1.0, min(halfSize.x, halfSize.y) - 0.5);\n"
            + "    float2 p = fragCoord - halfSize;\n"
            + "    float2 q = abs(p) - (halfSize - float2(r));\n"
            + "    float sdf = length(max(q, float2(0.0))) + min(max(q.x, q.y), 0.0) - r;\n"
            + "    float distIn = max(0.0, -sdf);\n"
            + "    float2 dPos = max(q, float2(0.0));\n"
            + "    float dLen = length(dPos);\n"
            + "    float2 cNorm = (dLen > 0.001) ? (dPos / dLen) : ((q.x > q.y) ? float2(1.0, 0.0) : float2(0.0, 1.0));\n"
            + "    float2 n = sign(p) * cNorm;\n"
            + "    float effBevel = max(bevelPx, 4.0);\n"
            + "    float t = clamp(distIn / effBevel, 0.0, 1.0);\n"
            + "    float edgeMask = 1.0 - t;\n"
            + "    float refractCurve = edgeMask * edgeMask;\n"
            + "    float sharpRim = refractCurve * edgeMask;\n"
            + "    float2 refractOffset = -n * (refractCurve * effBevel * 1.15) - p * 0.024;\n"
            + "    float2 samplePos = clamp(fragCoord + refractOffset, float2(1.0), iResolution - float2(1.0));\n"
            + "    float2 disp = -n * (sharpRim * 6.8 * rimStrength);\n"
            + "    half4 sR = content.eval(clamp(samplePos + disp, float2(0.5), iResolution - float2(0.5)));\n"
            + "    half4 sG = content.eval(samplePos);\n"
            + "    half4 sB = content.eval(clamp(samplePos - disp, float2(0.5), iResolution - float2(0.5)));\n"
            + "    half3 base = half3(sR.r, sG.g, sB.b);\n"
            + "    float darkLift = 1.0 - smoothstep(0.05, 0.48, artLuminance);\n"
            + "    float brightContrast = smoothstep(0.46, 0.95, artLuminance);\n"
            + "    base *= half(1.0 - brightContrast * 0.22);\n"
            + "    half3 crystalLift = max(base * half(1.10), half3(0.16, 0.18, 0.22));\n"
            + "    base = mix(base, crystalLift, half(darkLift * 0.48));\n"
            + "    half3 crystalTint = half3(0.95, 0.97, 1.0);\n"
            + "    float normOp = clamp((glassOpacity - 0.08) / 0.77, 0.0, 1.0);\n"
            + "    float milkAmt = mix(0.05, 0.19, normOp) * (0.76 + 0.28 * (1.0 - artLuminance));\n"
            + "    base = mix(base, crystalTint, half(milkAmt));\n"
            + "    float2 l1 = normalize(float2(-0.38, -0.92));\n"
            + "    float2 l2 = normalize(float2(0.44, 0.90));\n"
            + "    float keyRaw = clamp(dot(n, l1), 0.0, 1.0);\n"
            + "    float bounceRaw = clamp(dot(n, l2), 0.0, 1.0);\n"
            + "    float keySpot = keyRaw * keyRaw;\n"
            + "    float bounceSpot = bounceRaw * bounceRaw;\n"
            + "    float crispEdge = smoothstep(2.4, 0.0, distIn);\n"
            + "    float causticBand = refractCurve * (0.14 + 0.85 * keySpot + 0.62 * bounceSpot);\n"
            + "    float topArch = clamp(1.0 - (fragCoord.y / max(iResolution.y * 0.34, 1.0)), 0.0, 1.0);\n"
            + "    base += half3(half(topArch * topArch * 0.085));\n"
            + "    float rimGlow = rimStrength * (crispEdge * (0.06 + 0.42 * keySpot + 0.26 * bounceSpot) + causticBand * 0.14);\n"
            + "    base += half3(half(rimGlow * 0.96), half(rimGlow * 0.98), half(rimGlow));\n"
            + "    return half4(clamp(base, half3(0.0), half3(1.0)), 1.0);\n"
            + "}\n";

    public static class GlassConfig {
        public boolean enabled = true;
        public int blurRadius = 72;
        public int bgArtBlur = 22;
        public int glassOpacity = 28;
        public boolean specularRim = true;
        public boolean fullscreenArt = true;
        public boolean hideNowBarWhenPlaying = true;
        public boolean hideFingerprintUi = true;
        public boolean hideChargingText = false;
        public int bottomOffsetDp = 118;
        public int cornerRadiusDp = 28;

        public static GlassConfig fromIntent(Intent intent, GlassConfig fallback) {
            GlassConfig c = new GlassConfig();
            if (intent == null) return fallback != null ? fallback : c;
            GlassConfig fb = fallback != null ? fallback : c;
            c.enabled = intent.getBooleanExtra("enabled", fb.enabled);
            c.blurRadius = intent.getIntExtra("blur_radius", fb.blurRadius);
            c.bgArtBlur = intent.getIntExtra("bg_art_blur", fb.bgArtBlur);
            c.glassOpacity = intent.getIntExtra("glass_opacity", fb.glassOpacity);
            c.specularRim = intent.getBooleanExtra("specular_rim", fb.specularRim);
            c.fullscreenArt = intent.getBooleanExtra("fullscreen_art", fb.fullscreenArt);
            c.hideNowBarWhenPlaying = intent.getBooleanExtra("hide_nowbar_when_playing", fb.hideNowBarWhenPlaying);
            c.hideFingerprintUi = intent.getBooleanExtra("hide_fingerprint_ui", fb.hideFingerprintUi);
            c.hideChargingText = intent.getBooleanExtra("hide_charging_text", fb.hideChargingText);
            c.bottomOffsetDp = intent.getIntExtra("bottom_offset_dp", fb.bottomOffsetDp);
            c.cornerRadiusDp = intent.getIntExtra("corner_radius_dp", fb.cornerRadiusDp);
            return c;
        }
    }

    public MediaController activeController;
    public Runnable onOutputSwitcherClick;

    private final boolean isPreview;
    private GlassConfig config = new GlassConfig();
    private boolean isPlayingState = true;
    private long trackDurationMs = 222_000L;
    private long currentPositionMs = 21_000L;
    private boolean userSeeking = false;
    private Bitmap currentAlbumArt = null;
    private Bitmap sampledLuminanceBitmap = null;
    private float sampledArtLuminance = 0.45f;
    private View backdropReferenceView = null;

    private final FrameLayout glassBodyFrame;
    private final ImageView internalFrostedArtLayer;
    private final View glassSheenOverlay;

    private RuntimeShader cachedGlassShader;
    private boolean agslShaderActive = false;
    private int lastEffectW = -1;
    private int lastEffectH = -1;
    private int lastEffectBlurR = -1;
    private int lastEffectBgBlur = -1;
    private int lastEffectOpacity = -1;
    private boolean lastEffectSpecular = true;
    private float lastEffectRadius = -1f;
    private float lastEffectLum = -1f;

    private final TextView cosTitle;
    private final TextView cosArtist;
    private final TextView cosElapsed;
    private final TextView cosTotal;
    private final ColorOsProgressSlider cosProgressSlider;
    private final ImageView cosBtnPrev;
    private final ImageView cosBtnPlayPause;
    private final FrameLayout cosBtnPlayCircle;
    private final ImageView cosBtnNext;
    private final ImageView cosBtnOutput;
    private final View aodDimOverlay;

    // Collapsed pill, sized and placed like the stock Now Bar media pill; a tap expands it into
    // the full card, as the Now Bar does.
    private static final int PILL_WIDTH_DP = 226;
    private static final int PILL_HEIGHT_DP = 60;
    private static final int PILL_BOTTOM_DP = 190;
    private static final int CARD_BOTTOM_DP = 32;
    // GlassLayer draws real glass (live capture) behind the player; the upstream cover-blur
    // imitation, sheen and shadow are switched off.
    private static final boolean LIVE_GLASS = true;
    private ImageView expandedArt;
    private static final int CARD_SIDE_DP = 16;
    private final LinearLayout pillRow;
    private final LinearLayout colorOsContainer;
    private final ImageView pillArt;
    private final TextView pillTitle;
    private final ImageView pillPlayPause;
    private boolean expanded = false;
    private float currentDozeAmount = 0f;

    public GlassMusicCardView(Context context, boolean isPreview) {
        super(context);
        this.isPreview = isPreview;

        int pad = dp(OUTER_SHADOW_PAD_DP);
        setPadding(pad, pad, pad, pad);
        setClipChildren(false);
        setClipToPadding(false);
        setClipToOutline(false);

        // Inner clipped glass slab carrying the optical backdrop, refraction shader, and controls
        glassBodyFrame = new FrameLayout(context);
        glassBodyFrame.setClipToOutline(true);

        // 0. Internal blurred/refracted artwork backdrop aligned to the background cover
        internalFrostedArtLayer = new ImageView(context) {
            @Override
            protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
                setMeasuredDimension(
                        MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.EXACTLY ? MeasureSpec.getSize(widthMeasureSpec) : 0,
                        MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.EXACTLY ? MeasureSpec.getSize(heightMeasureSpec) : 0
                );
            }
        };
        internalFrostedArtLayer.setScaleType(ImageView.ScaleType.MATRIX);
        internalFrostedArtLayer.setVisibility(View.GONE);
        glassBodyFrame.addView(internalFrostedArtLayer, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
        ));

        // 1. Crisp 3D specular rim & glass sheen overlay
        glassSheenOverlay = new View(context) {
            @Override
            protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
                setMeasuredDimension(
                        MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.EXACTLY ? MeasureSpec.getSize(widthMeasureSpec) : 0,
                        MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.EXACTLY ? MeasureSpec.getSize(heightMeasureSpec) : 0
                );
            }
        };
        glassBodyFrame.addView(glassSheenOverlay, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
        ));

        // 2. ColorOS 16/17 + Apple Liquid Glass Foreground Content
        colorOsContainer = new LinearLayout(context);
        colorOsContainer.setOrientation(LinearLayout.VERTICAL);
        colorOsContainer.setGravity(Gravity.CENTER_HORIZONTAL);
        colorOsContainer.setPadding(dp(20), dp(14), dp(20), dp(13));

        cosTitle = new TextView(context);
        cosTitle.setText("expectations");
        cosTitle.setTextColor(Color.WHITE);
        cosTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f);
        cosTitle.setTypeface(createWeightTypeface(600));
        cosTitle.setGravity(Gravity.CENTER);
        cosTitle.setMaxLines(1);
        cosTitle.setEllipsize(TextUtils.TruncateAt.END);
        cosTitle.setShadowLayer(dp(4), 0f, dp(1), Color.parseColor("#38000000"));

        cosArtist = new TextView(context);
        cosArtist.setText("Olivia Rodrigo");
        cosArtist.setTextColor(Color.parseColor("#D6FFFFFF"));
        cosArtist.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        cosArtist.setTypeface(createWeightTypeface(400));
        cosArtist.setGravity(Gravity.CENTER);
        cosArtist.setMaxLines(1);
        cosArtist.setEllipsize(TextUtils.TruncateAt.END);
        cosArtist.setShadowLayer(dp(3), 0f, dp(1), Color.parseColor("#2A000000"));
        cosArtist.setPadding(0, dp(2), 0, dp(8));

        LinearLayout cosSeekRow = new LinearLayout(context);
        cosSeekRow.setOrientation(LinearLayout.HORIZONTAL);
        cosSeekRow.setGravity(Gravity.CENTER_VERTICAL);
        cosSeekRow.setPadding(0, dp(1), 0, dp(8));

        cosElapsed = new TextView(context);
        cosElapsed.setText("00:21");
        cosElapsed.setTextColor(Color.parseColor("#E6FFFFFF"));
        cosElapsed.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.2f);
        cosElapsed.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        cosElapsed.setFontFeatureSettings("tnum");
        cosElapsed.setShadowLayer(dp(2), 0f, dp(0.5f), Color.parseColor("#24000000"));

        cosProgressSlider = new ColorOsProgressSlider(context);

        cosTotal = new TextView(context);
        cosTotal.setText("03:42");
        cosTotal.setTextColor(Color.parseColor("#E6FFFFFF"));
        cosTotal.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.2f);
        cosTotal.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        cosTotal.setFontFeatureSettings("tnum");
        cosTotal.setShadowLayer(dp(2), 0f, dp(0.5f), Color.parseColor("#24000000"));

        cosSeekRow.addView(cosElapsed);
        LinearLayout.LayoutParams seekLp = new LinearLayout.LayoutParams(0, dp(30), 1f);
        seekLp.setMarginStart(dp(8));
        seekLp.setMarginEnd(dp(8));
        cosSeekRow.addView(cosProgressSlider, seekLp);
        cosSeekRow.addView(cosTotal);

        FrameLayout cosControlsRow = new FrameLayout(context);
        cosControlsRow.setClipChildren(false);
        cosControlsRow.setPadding(dp(4), dp(1), dp(4), 0);

        LinearLayout cosCenterCluster = new LinearLayout(context);
        cosCenterCluster.setOrientation(LinearLayout.HORIZONTAL);
        cosCenterCluster.setGravity(Gravity.CENTER);
        cosCenterCluster.setClipChildren(false);

        cosBtnPrev = new ImageView(context);
        cosBtnPrev.setImageDrawable(MediaVectorIcons.prevSkip(Color.WHITE, true));
        cosBtnPrev.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        cosBtnPrev.setPadding(dp(9), dp(9), dp(9), dp(9));
        attachPressBounce(cosBtnPrev);
        cosBtnPrev.setOnClickListener(v -> {
            if (activeController != null) {
                try { activeController.getTransportControls().skipToPrevious(); } catch (Throwable ignored) {}
            }
        });

        cosBtnPlayCircle = new FrameLayout(context);
        cosBtnPlayCircle.setBackground(new GlassPillButtonDrawable());
        attachPressBounce(cosBtnPlayCircle);
        cosBtnPlayCircle.setOnClickListener(v -> togglePlayPause());

        cosBtnPlayPause = new ImageView(context);
        cosBtnPlayPause.setImageDrawable(MediaVectorIcons.playPause(Color.WHITE, true));
        cosBtnPlayPause.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        cosBtnPlayPause.setPadding(dp(13), dp(13), dp(13), dp(13));
        cosBtnPlayCircle.addView(cosBtnPlayPause, new FrameLayout.LayoutParams(dp(50), dp(50), Gravity.CENTER));

        cosBtnNext = new ImageView(context);
        cosBtnNext.setImageDrawable(MediaVectorIcons.nextSkip(Color.WHITE, true));
        cosBtnNext.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        cosBtnNext.setPadding(dp(9), dp(9), dp(9), dp(9));
        attachPressBounce(cosBtnNext);
        cosBtnNext.setOnClickListener(v -> {
            if (activeController != null) {
                try { activeController.getTransportControls().skipToNext(); } catch (Throwable ignored) {}
            }
        });

        LinearLayout.LayoutParams prevLp = new LinearLayout.LayoutParams(dp(40), dp(40));
        prevLp.setMarginEnd(dp(22));
        cosCenterCluster.addView(cosBtnPrev, prevLp);
        cosCenterCluster.addView(cosBtnPlayCircle, new LinearLayout.LayoutParams(dp(50), dp(50)));
        LinearLayout.LayoutParams nextLp = new LinearLayout.LayoutParams(dp(40), dp(40));
        nextLp.setMarginStart(dp(22));
        cosCenterCluster.addView(cosBtnNext, nextLp);

        cosBtnOutput = new ImageView(context);
        cosBtnOutput.setImageDrawable(MediaVectorIcons.airplayOutput(Color.WHITE));
        cosBtnOutput.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        cosBtnOutput.setPadding(dp(8), dp(8), dp(8), dp(8));
        attachPressBounce(cosBtnOutput);
        cosBtnOutput.setOnClickListener(v -> launchOutputSwitcher());

        cosControlsRow.addView(cosCenterCluster, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER
        ));
        cosControlsRow.addView(cosBtnOutput, new FrameLayout.LayoutParams(
                dp(38), dp(38), Gravity.END | Gravity.CENTER_VERTICAL
        ));

        // Expanded card in the One UI layout: the cover on top, then title, artist, seek bar and controls.
        expandedArt = new ImageView(context) {
            @Override
            protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
                int w = MeasureSpec.getSize(widthMeasureSpec);
                setMeasuredDimension(w, w);
            }
        };
        expandedArt.setScaleType(ImageView.ScaleType.CENTER_CROP);
        expandedArt.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), dp(22));
            }
        });
        expandedArt.setClipToOutline(true);
        LinearLayout.LayoutParams artLp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        artLp.bottomMargin = dp(14);
        colorOsContainer.addView(expandedArt, artLp);
        colorOsContainer.addView(cosTitle);
        colorOsContainer.addView(cosArtist);
        colorOsContainer.addView(cosSeekRow, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ));
        colorOsContainer.addView(cosControlsRow, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ));

        glassBodyFrame.addView(colorOsContainer, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT
        ));

        pillRow = new LinearLayout(context);
        pillRow.setOrientation(LinearLayout.HORIZONTAL);
        pillRow.setGravity(Gravity.CENTER_VERTICAL);
        pillRow.setPadding(dp(10), 0, dp(10), 0);

        pillArt = new ImageView(context);
        pillArt.setScaleType(ImageView.ScaleType.CENTER_CROP);
        pillArt.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                outline.setOval(0, 0, view.getWidth(), view.getHeight());
            }
        });
        pillArt.setClipToOutline(true);
        pillRow.addView(pillArt, new LinearLayout.LayoutParams(dp(40), dp(40)));

        pillTitle = new TextView(context);
        pillTitle.setTextColor(Color.WHITE);
        pillTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        pillTitle.setTypeface(createWeightTypeface(600));
        pillTitle.setSingleLine(true);
        pillTitle.setEllipsize(TextUtils.TruncateAt.MARQUEE);
        pillTitle.setMarqueeRepeatLimit(-1);
        pillTitle.setSelected(true);
        pillTitle.setShadowLayer(dp(3), 0f, dp(1), Color.parseColor("#38000000"));
        LinearLayout.LayoutParams pillTitleLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        pillTitleLp.setMarginStart(dp(10));
        pillTitleLp.setMarginEnd(dp(4));
        pillRow.addView(pillTitle, pillTitleLp);

        pillPlayPause = new ImageView(context);
        pillPlayPause.setImageDrawable(MediaVectorIcons.playPause(Color.WHITE, true));
        pillPlayPause.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        pillPlayPause.setPadding(dp(9), dp(9), dp(9), dp(9));
        attachPressBounce(pillPlayPause);
        pillPlayPause.setOnClickListener(v -> togglePlayPause());
        pillRow.addView(pillPlayPause, new LinearLayout.LayoutParams(dp(40), dp(40)));

        ImageView pillNext = new ImageView(context);
        pillNext.setImageDrawable(MediaVectorIcons.nextSkip(Color.WHITE, true));
        pillNext.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        pillNext.setPadding(dp(9), dp(9), dp(9), dp(9));
        attachPressBounce(pillNext);
        pillNext.setOnClickListener(v -> {
            if (activeController != null) {
                try { activeController.getTransportControls().skipToNext(); } catch (Throwable ignored) {}
            }
        });
        pillRow.addView(pillNext, new LinearLayout.LayoutParams(dp(40), dp(40)));

        glassBodyFrame.addView(pillRow, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, dp(PILL_HEIGHT_DP)
        ));

        // 3. AOD burn-in protection & OLED dimming overlay
        aodDimOverlay = new View(context) {
            @Override
            protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
                setMeasuredDimension(
                        MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.EXACTLY ? MeasureSpec.getSize(widthMeasureSpec) : 0,
                        MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.EXACTLY ? MeasureSpec.getSize(heightMeasureSpec) : 0
                );
            }
        };
        aodDimOverlay.setBackgroundColor(Color.BLACK);
        aodDimOverlay.setAlpha(0f);
        aodDimOverlay.setVisibility(View.GONE);
        glassBodyFrame.addView(aodDimOverlay, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
        ));

        addView(glassBodyFrame, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT
        ));

        setOnClickListener(v -> setExpanded(!expanded));
        if (LIVE_GLASS) PlayerGlass.attach(glassBodyFrame, () -> (float) dp(config.cornerRadiusDp));
        applyConfig(config);
        applyMode();
    }

    /** Pill (stock Now Bar size and place) or full card. */
    public void setExpanded(boolean expand) {
        if (expanded == expand) return;
        // Grow from the pill into the card (and back) the way the Now Bar does.
        if (getParent() instanceof ViewGroup) {
            AutoTransition t = new AutoTransition();
            t.setDuration(340);
            t.setInterpolator(new PathInterpolator(0.2f, 0f, 0f, 1f));
            TransitionManager.beginDelayedTransition((ViewGroup) getParent(), t);
        }
        expanded = expand;
        applyMode();
    }

    private void applyMode() {
        pillRow.setVisibility(expanded ? View.GONE : View.VISIBLE);
        colorOsContainer.setVisibility(expanded ? View.VISIBLE : View.GONE);
        config.cornerRadiusDp = expanded ? 28 : PILL_HEIGHT_DP / 2;
        applyConfig(config);
        int pad = dp(OUTER_SHADOW_PAD_DP);
        if (getLayoutParams() instanceof FrameLayout.LayoutParams) {
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) getLayoutParams();
            lp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
            lp.width = expanded ? FrameLayout.LayoutParams.MATCH_PARENT : dp(PILL_WIDTH_DP) + pad * 2;
            int side = expanded ? Math.max(0, dp(CARD_SIDE_DP) - pad) : 0;
            int bottom = Math.max(0, dp(expanded ? CARD_BOTTOM_DP : PILL_BOTTOM_DP) - pad);
            lp.setMargins(side, 0, side, bottom);
            setLayoutParams(lp);
        }
        lastEffectW = -1;
        post(this::refreshBlurEngine);
    }

    @Override
    public void setVisibility(int visibility) {
        // The Now Bar folds back to its pill when the lock screen goes away; so does this card.
        if (visibility != View.VISIBLE && expanded) setExpanded(false);
        super.setVisibility(visibility);
    }

    public void setDozeAmount(float amount) {
        float clamped = Math.max(0f, Math.min(1f, amount));
        if (Math.abs(clamped - this.currentDozeAmount) < 0.005f) {
            return;
        }
        this.currentDozeAmount = clamped;
        // Darken overall card luminance on AOD/sleep to preserve AMOLED pixel lifespan without letting wallpaper bleed through
        setAlpha(1f - clamped * 0.24f);
        if (aodDimOverlay != null) {
            if (clamped > 0f) {
                aodDimOverlay.setVisibility(View.VISIBLE);
                aodDimOverlay.setAlpha(clamped * 0.72f);
            } else {
                aodDimOverlay.setAlpha(0f);
                aodDimOverlay.setVisibility(View.GONE);
            }
        }
        // Dim bright white specular rims & glass sheen cleanly during AOD
        if (glassSheenOverlay != null) {
            glassSheenOverlay.setAlpha(1f - clamped * 0.85f);
        }
        invalidate();
    }

    public void applyConfig(GlassConfig newConfig) {
        this.config = newConfig;
        final float radiusPx = dp(newConfig.cornerRadiusDp);

        setBackground(LIVE_GLASS ? null : new OuterGlassShadowDrawable(radiusPx));

        glassBodyFrame.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), radiusPx);
            }
        });
        glassBodyFrame.setClipToOutline(true);

        refreshBlurEngine();
        glassSheenOverlay.setBackground(LIVE_GLASS ? null : new LiquidGlassDrawable(newConfig, radiusPx));
        invalidate();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        updateInternalArtMatrix();
        refreshBlurEngine();
    }

    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        super.onLayout(changed, left, top, right, bottom);
        updateInternalArtMatrix();
        post(() -> {
            updateInternalArtMatrix();
            refreshBlurEngine();
        });
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        post(() -> {
            applyMode();
            updateInternalArtMatrix();
            refreshBlurEngine();
        });
    }

    public void syncBackdropAlignment() {
        updateInternalArtMatrix();
        post(this::updateInternalArtMatrix);
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        if (!isPreview && getParent() != null) {
            int act = ev.getActionMasked();
            if (act == MotionEvent.ACTION_DOWN || act == MotionEvent.ACTION_MOVE) {
                getParent().requestDisallowInterceptTouchEvent(true);
            } else if (act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_CANCEL) {
                getParent().requestDisallowInterceptTouchEvent(false);
            }
        }
        return super.dispatchTouchEvent(ev);
    }

    private float computeBottomArtLuminance(Bitmap bmp) {
        if (bmp == null || bmp.isRecycled()) return 0.42f;
        if (bmp == sampledLuminanceBitmap) return sampledArtLuminance;
        sampledLuminanceBitmap = bmp;
        try {
            Bitmap readable = bmp;
            if (Build.VERSION.SDK_INT >= 26 && bmp.getConfig() == Bitmap.Config.HARDWARE) {
                Bitmap copy = bmp.copy(Bitmap.Config.ARGB_8888, false);
                if (copy == null) {
                    sampledArtLuminance = 0.35f;
                    return sampledArtLuminance;
                }
                readable = copy;
            }
            int w = readable.getWidth();
            int h = readable.getHeight();
            if (w <= 0 || h <= 0) return 0.42f;

            double sum = 0.0;
            int count = 0;
            int yStart = (int) (h * 0.56f);
            int yEnd = Math.max(yStart + 1, (int) (h * 0.92f));
            int stepX = Math.max(1, w / 8);
            int stepY = Math.max(1, (yEnd - yStart) / 6);
            for (int y = yStart; y < yEnd; y += stepY) {
                for (int x = stepX / 2; x < w; x += stepX) {
                    int c = readable.getPixel(x, y);
                    float lum = (0.2126f * Color.red(c) + 0.7152f * Color.green(c) + 0.0722f * Color.blue(c)) / 255f;
                    sum += lum;
                    count++;
                }
            }
            if (readable != bmp) {
                readable.recycle();
            }
            sampledArtLuminance = count > 0 ? (float) (sum / count) : 0.42f;
        } catch (Throwable ignored) {
            sampledArtLuminance = 0.35f;
        }
        return sampledArtLuminance;
    }

    /**
     * Multi-step deterministic ambient drop shadow drawn strictly outside `glassBodyFrame` via
     * `clipOutPath` so translucent glass never darkens its own interior.
     */
    private final class OuterGlassShadowDrawable extends Drawable {
        private final float radiusPx;
        private final Paint ringPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path clipPath = new Path();
        private final RectF innerRect = new RectF();
        private final RectF shadowRect = new RectF();

        OuterGlassShadowDrawable(float radiusPx) {
            this.radiusPx = radiusPx;
            ringPaint.setStyle(Paint.Style.FILL);
        }

        @Override
        public void draw(Canvas canvas) {
            Rect b = getBounds();
            float pad = dp(OUTER_SHADOW_PAD_DP);
            float w = b.width();
            float h = b.height();
            if (w <= pad * 2f || h <= pad * 2f) return;

            innerRect.set(b.left + pad, b.top + pad, b.right - pad, b.bottom - pad);
            clipPath.reset();
            clipPath.addRoundRect(innerRect, radiusPx, radiusPx, Path.Direction.CW);

            int save = canvas.save();
            canvas.clipOutPath(clipPath);

            // Soft layered elevation falloff (6 bands expanding from the glass perimeter)
            float shadowFade = Math.max(0f, 1f - currentDozeAmount * 0.90f);
            if (shadowFade > 0.02f) {
                float dy = dp(3.0f);
                float[] spreads = new float[]{dp(8.5f), dp(6.2f), dp(4.3f), dp(2.7f), dp(1.4f), dp(0.7f)};
                int[] alphas = new int[]{6, 10, 14, 18, 22, 34};
                for (int i = 0; i < spreads.length; i++) {
                    float s = spreads[i];
                    shadowRect.set(innerRect.left - s, innerRect.top - s * 0.65f + dy,
                            innerRect.right + s, innerRect.bottom + s + dy);
                    int a = Math.round(alphas[i] * shadowFade);
                    if (a > 0) {
                        ringPaint.setColor(Color.argb(a, 4, 8, 16));
                        canvas.drawRoundRect(shadowRect, radiusPx + s, radiusPx + s, ringPaint);
                    }
                }
            }

            canvas.restoreToCount(save);
        }

        @Override public void setAlpha(int alpha) {}
        @Override public void setColorFilter(ColorFilter colorFilter) {}
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    /**
     * Crisp 3D rim glints & bevel highlights over the GPU Liquid Glass shader (or translucent
     * crystalline glaze when falling back to SemBlurInfo live-wallpaper blur).
     */
    private final class LiquidGlassDrawable extends Drawable {
        private final GlassConfig cfg;
        private final float radiusPx;
        private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint sheenPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint rimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint innerRimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF cardRect = new RectF();
        private final RectF innerRect = new RectF();
        private int lastW = -1;
        private int lastH = -1;
        private boolean lastShaderFlag = false;

        LiquidGlassDrawable(GlassConfig cfg, float radiusPx) {
            this.cfg = cfg;
            this.radiusPx = radiusPx;
            rimPaint.setStyle(Paint.Style.STROKE);
            innerRimPaint.setStyle(Paint.Style.STROKE);
        }

        private void rebuildShaders(int w, int h) {
            if (w <= 0 || h <= 0) return;
            lastW = w;
            lastH = h;
            lastShaderFlag = agslShaderActive;

            if (agslShaderActive) {
                fillPaint.setShader(new LinearGradient(
                        0f, 0f, 0f, h,
                        new int[]{
                                Color.parseColor("#20FFFFFF"),
                                Color.parseColor("#02FFFFFF"),
                                Color.parseColor("#0AFFFFFF")
                        },
                        new float[]{0f, 0.36f, 1f},
                        Shader.TileMode.CLAMP
                ));
                sheenPaint.setShader(new LinearGradient(
                        0f, 0f, w * 0.40f, h * 0.48f,
                        new int[]{
                                Color.parseColor("#1CFFFFFF"),
                                Color.TRANSPARENT
                        },
                        null,
                        Shader.TileMode.CLAMP
                ));
            } else {
                int clamped = Math.max(10, Math.min(85, cfg.glassOpacity));
                int topAlpha = Math.round(clamped * 2.0f);
                int midAlpha = Math.round(clamped * 0.95f);
                int botAlpha = Math.round(clamped * 1.45f);

                fillPaint.setShader(new LinearGradient(
                        0f, 0f, 0f, h,
                        new int[]{
                                Color.argb(topAlpha, 236, 242, 250),
                                Color.argb(midAlpha, 200, 212, 228),
                                Color.argb(botAlpha, 216, 226, 240)
                        },
                        new float[]{0f, 0.50f, 1f},
                        Shader.TileMode.CLAMP
                ));

                sheenPaint.setShader(new LinearGradient(
                        0f, 0f, w * 0.38f, h,
                        new int[]{
                                Color.parseColor("#34FFFFFF"),
                                Color.parseColor("#08FFFFFF"),
                                Color.parseColor("#16080C14"),
                                Color.parseColor("#22FFFFFF")
                        },
                        new float[]{0f, 0.34f, 0.74f, 1f},
                        Shader.TileMode.CLAMP
                ));
            }

            if (cfg.specularRim) {
                rimPaint.setStrokeWidth(dp(agslShaderActive ? 0.78f : 1.15f));
                rimPaint.setShader(new LinearGradient(
                        0f, 0f, w * 0.85f, h,
                        new int[]{
                                Color.parseColor("#CEFFFFFF"),
                                Color.parseColor("#16FFFFFF"),
                                Color.parseColor("#12FFFFFF"),
                                Color.parseColor("#88FFFFFF")
                        },
                        new float[]{0f, 0.30f, 0.70f, 1f},
                        Shader.TileMode.CLAMP
                ));

                innerRimPaint.setStrokeWidth(dp(agslShaderActive ? 0.65f : 0.90f));
                innerRimPaint.setShader(new LinearGradient(
                        0f, 0f, 0f, h,
                        new int[]{
                                Color.parseColor(agslShaderActive ? "#26FFFFFF" : "#48FFFFFF"),
                                Color.TRANSPARENT,
                                Color.TRANSPARENT,
                                Color.parseColor(agslShaderActive ? "#12FFFFFF" : "#24FFFFFF")
                        },
                        new float[]{0f, 0.22f, 0.78f, 1f},
                        Shader.TileMode.CLAMP
                ));
            }
        }

        @Override
        public void draw(Canvas canvas) {
            Rect b = getBounds();
            int w = b.width();
            int h = b.height();
            if (w <= 0 || h <= 0) return;
            if (w != lastW || h != lastH || lastShaderFlag != agslShaderActive) {
                rebuildShaders(w, h);
            }

            cardRect.set(b.left, b.top, b.right, b.bottom);
            canvas.drawRoundRect(cardRect, radiusPx, radiusPx, fillPaint);
            canvas.drawRoundRect(cardRect, radiusPx, radiusPx, sheenPaint);

            if (cfg.specularRim) {
                float halfStroke = dp(agslShaderActive ? 0.39f : 0.58f);
                cardRect.inset(halfStroke, halfStroke);
                canvas.drawRoundRect(cardRect, Math.max(0f, radiusPx - halfStroke), Math.max(0f, radiusPx - halfStroke), rimPaint);

                float bevelInset = dp(1.25f);
                innerRect.set(b.left + bevelInset, b.top + bevelInset, b.right - bevelInset, b.bottom - bevelInset);
                float ir = Math.max(0f, radiusPx - bevelInset);
                canvas.drawRoundRect(innerRect, ir, ir, innerRimPaint);
            }
        }

        @Override public void setAlpha(int alpha) {}
        @Override public void setColorFilter(ColorFilter colorFilter) {}
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    /**
     * Tactile 3D Liquid Glass circle button for the central Play/Pause control.
     */
    private final class GlassPillButtonDrawable extends Drawable {
        private final Paint shadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint rimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint innerGlowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private int lastW = -1;
        private int lastH = -1;

        GlassPillButtonDrawable() {
            shadowPaint.setStyle(Paint.Style.FILL);
            shadowPaint.setColor(Color.parseColor("#1E000000"));
            rimPaint.setStyle(Paint.Style.STROKE);
            innerGlowPaint.setStyle(Paint.Style.STROKE);
        }

        private void rebuild(int w, int h) {
            lastW = w;
            lastH = h;
            fillPaint.setShader(new LinearGradient(
                    0f, 0f, w * 0.35f, h,
                    new int[]{
                            Color.parseColor("#54FFFFFF"),
                            Color.parseColor("#24FFFFFF"),
                            Color.parseColor("#3CFFFFFF")
                    },
                    new float[]{0f, 0.50f, 1f},
                    Shader.TileMode.CLAMP
            ));
            rimPaint.setStrokeWidth(dp(0.85f));
            rimPaint.setShader(new LinearGradient(
                    0f, 0f, w, h,
                    new int[]{
                            Color.parseColor("#DCFFFFFF"),
                            Color.parseColor("#1EFFFFFF"),
                            Color.parseColor("#98FFFFFF")
                    },
                    new float[]{0f, 0.50f, 1f},
                    Shader.TileMode.CLAMP
            ));
            innerGlowPaint.setStrokeWidth(dp(0.8f));
            innerGlowPaint.setShader(new LinearGradient(
                    0f, 0f, 0f, h,
                    new int[]{
                            Color.parseColor("#28FFFFFF"),
                            Color.TRANSPARENT,
                            Color.parseColor("#12FFFFFF")
                    },
                    null,
                    Shader.TileMode.CLAMP
            ));
        }

        @Override
        public void draw(Canvas canvas) {
            Rect b = getBounds();
            int w = b.width();
            int h = b.height();
            if (w <= 0 || h <= 0) return;
            if (w != lastW || h != lastH) rebuild(w, h);

            float cx = b.exactCenterX();
            float cy = b.exactCenterY();
            float r = Math.min(w, h) * 0.5f - dp(0.5f);

            canvas.drawCircle(cx, cy + dp(1.2f), r, shadowPaint);
            canvas.drawCircle(cx, cy, r, fillPaint);
            canvas.drawCircle(cx, cy, Math.max(0f, r - dp(0.42f)), rimPaint);
            canvas.drawCircle(cx, cy, Math.max(0f, r - dp(1.1f)), innerGlowPaint);
        }

        @Override public void setAlpha(int alpha) {}
        @Override public void setColorFilter(ColorFilter colorFilter) {}
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    private void refreshBlurEngine() {
        if (LIVE_GLASS) {
            internalFrostedArtLayer.setVisibility(View.GONE);
            glassBodyFrame.invalidate();
            return;
        }
        final float radiusPx = dp(config.cornerRadiusDp);
        final int blurR = Math.max(18, Math.min(120, config.blurRadius));
        final boolean showInternalArt = currentAlbumArt != null;

        if (showInternalArt) {
            if (!isPreview) {
                try {
                    Class<?> blurInfoClass = Class.forName("android.view.SemBlurInfo");
                    View.class.getMethod("semSetBlurInfo", blurInfoClass).invoke(this, new Object[]{null});
                    View.class.getMethod("semSetBlurInfo", blurInfoClass).invoke(glassBodyFrame, new Object[]{null});
                } catch (Throwable ignored) {}
            }

            internalFrostedArtLayer.setVisibility(View.VISIBLE);
            internalFrostedArtLayer.setImageBitmap(currentAlbumArt);
            updateInternalArtMatrix();

            int w = glassBodyFrame.getWidth();
            int h = glassBodyFrame.getHeight();
            float artLum = computeBottomArtLuminance(currentAlbumArt);

            if (w == lastEffectW && h == lastEffectH && blurR == lastEffectBlurR
                    && config.bgArtBlur == lastEffectBgBlur && config.glassOpacity == lastEffectOpacity
                    && config.specularRim == lastEffectSpecular && radiusPx == lastEffectRadius
                    && Math.abs(artLum - lastEffectLum) < 0.01f && agslShaderActive) {
                return;
            }
            lastEffectW = w;
            lastEffectH = h;
            lastEffectBlurR = blurR;
            lastEffectBgBlur = config.bgArtBlur;
            lastEffectOpacity = config.glassOpacity;
            lastEffectSpecular = config.specularRim;
            lastEffectRadius = radiusPx;
            lastEffectLum = artLum;

            float cardBlur = config.fullscreenArt
                    ? Math.max(18f, blurR * 0.36f + config.bgArtBlur * 0.25f)
                    : Math.max(15f, blurR * 0.34f);
            cardBlur = Math.min(44f, cardBlur);

            try {
                ColorMatrix sat = new ColorMatrix();
                sat.setSaturation(1.18f);
                RenderEffect satEffect = RenderEffect.createColorFilterEffect(new ColorMatrixColorFilter(sat));
                RenderEffect blurEffect = RenderEffect.createBlurEffect(cardBlur, cardBlur, Shader.TileMode.MIRROR);
                RenderEffect baseChain = RenderEffect.createChainEffect(blurEffect, satEffect);

                if (Build.VERSION.SDK_INT >= 33 && w > 8 && h > 8) {
                    if (cachedGlassShader == null) {
                        cachedGlassShader = new RuntimeShader(LIQUID_GLASS_AGSL);
                    }
                    cachedGlassShader.setFloatUniform("iResolution", (float) w, (float) h);
                    cachedGlassShader.setFloatUniform("cornerRadius", radiusPx);
                    cachedGlassShader.setFloatUniform("bevelPx", (float) dp(22));
                    cachedGlassShader.setFloatUniform("glassOpacity", Math.max(10, Math.min(85, config.glassOpacity)) / 100f);
                    cachedGlassShader.setFloatUniform("rimStrength", config.specularRim ? 1.0f : 0.15f);
                    cachedGlassShader.setFloatUniform("artLuminance", artLum);

                    RenderEffect glassEffect = RenderEffect.createRuntimeShaderEffect(cachedGlassShader, "content");
                    internalFrostedArtLayer.setRenderEffect(RenderEffect.createChainEffect(glassEffect, baseChain));
                    agslShaderActive = true;
                } else {
                    internalFrostedArtLayer.setRenderEffect(baseChain);
                    agslShaderActive = false;
                }
            } catch (Throwable t) {
                agslShaderActive = false;
                try {
                    internalFrostedArtLayer.setRenderEffect(
                            RenderEffect.createBlurEffect(cardBlur, cardBlur, Shader.TileMode.MIRROR)
                    );
                } catch (Throwable ignored) {}
            }
            glassSheenOverlay.invalidate();
        } else {
            agslShaderActive = false;
            internalFrostedArtLayer.setVisibility(View.GONE);
            if (!isPreview) {
                try {
                    Class<?> builderClass = Class.forName("android.view.SemBlurInfo$Builder");
                    Object builder = builderClass.getConstructor(int.class).newInstance(0);
                    builderClass.getMethod("setRadius", int.class).invoke(builder, (int) Math.max(18f, blurR * 0.68f));
                    builderClass.getMethod("setBackgroundCornerRadius", float.class).invoke(builder, radiusPx);
                    Object blurInfo = builderClass.getMethod("build").invoke(builder);
                    View.class.getMethod("semSetBlurInfo", blurInfo.getClass()).invoke(glassBodyFrame, blurInfo);
                } catch (Throwable ignored) {}
            }
        }
    }

    /**
     * Aligns the internal blurred/refracted album art inside `glassBodyFrame` with the full-screen
     * CENTER_CROP album art behind the card (or `backdropReferenceView` in Settings live preview).
     */
    private void updateInternalArtMatrix() {
        Bitmap bmp = currentAlbumArt;
        int cardW = glassBodyFrame.getWidth();
        int cardH = glassBodyFrame.getHeight();
        if (bmp == null || cardW <= 0 || cardH <= 0) return;

        int refW = getResources().getDisplayMetrics().widthPixels;
        int refH = getResources().getDisplayMetrics().heightPixels;
        float relLeft = 0f;
        float relTop = 0f;

        int[] cardLoc = new int[2];
        glassBodyFrame.getLocationOnScreen(cardLoc);

        if (isPreview && backdropReferenceView != null && backdropReferenceView.getWidth() > 0 && backdropReferenceView.getHeight() > 0) {
            refW = backdropReferenceView.getWidth();
            refH = backdropReferenceView.getHeight();
            int[] refLoc = new int[2];
            backdropReferenceView.getLocationOnScreen(refLoc);
            relLeft = cardLoc[0] - refLoc[0];
            relTop = cardLoc[1] - refLoc[1];
        } else if (!isPreview) {
            relLeft = cardLoc[0];
            relTop = cardLoc[1];
            if (relLeft == 0f && relTop == 0f) {
                relLeft = getLeft() + dp(OUTER_SHADOW_PAD_DP);
                relTop = getTop() + dp(OUTER_SHADOW_PAD_DP);
            }
        } else {
            refW = cardW;
            refH = cardH;
        }

        int bw = bmp.getWidth();
        int bh = bmp.getHeight();
        if (bw <= 0 || bh <= 0 || refW <= 0 || refH <= 0) return;

        float scale = Math.max((float) refW / (float) bw, (float) refH / (float) bh);
        float dx = (refW - bw * scale) * 0.5f;
        float dy = (refH - bh * scale) * 0.5f;

        Matrix m = new Matrix();
        m.setScale(scale, scale);
        m.postTranslate(dx - relLeft, dy - relTop);
        internalFrostedArtLayer.setImageMatrix(m);
    }

    public void updateMediaState(
            String title,
            String artist,
            Bitmap albumArt,
            boolean isPlaying,
            long positionMs,
            long durationMs
    ) {
        this.isPlayingState = isPlaying;
        this.trackDurationMs = Math.max(1L, durationMs);
        this.currentPositionMs = Math.max(0L, Math.min(positionMs, this.trackDurationMs));
        boolean artChanged = (this.currentAlbumArt != albumArt);
        this.currentAlbumArt = albumArt;
        if (artChanged) {
            this.lastEffectLum = -1f;
        }

        cosTitle.setText(title);
        cosArtist.setText(artist);
        cosBtnPlayPause.setImageDrawable(MediaVectorIcons.playPause(Color.WHITE, isPlaying));
        pillPlayPause.setImageDrawable(MediaVectorIcons.playPause(Color.WHITE, isPlaying));
        pillTitle.setText(TextUtils.isEmpty(artist) ? title : title + " \u2022 " + artist);
        pillArt.setImageBitmap(albumArt);
        expandedArt.setImageBitmap(albumArt);

        refreshBlurEngine();
        updateSeekProgress(this.currentPositionMs, this.trackDurationMs);
    }

    public void updateSeekProgress(long positionMs, long durationMs) {
        if (userSeeking) return;
        this.trackDurationMs = Math.max(1L, durationMs);
        this.currentPositionMs = Math.max(0L, Math.min(positionMs, this.trackDurationMs));

        float fraction = (float) this.currentPositionMs / (float) this.trackDurationMs;
        cosProgressSlider.setFraction(fraction);

        cosElapsed.setText(formatTime(this.currentPositionMs));
        cosTotal.setText(formatTime(this.trackDurationMs));
    }

    private Typeface createWeightTypeface(int weight) {
        try {
            return Typeface.create(Typeface.SANS_SERIF, weight, false);
        } catch (Throwable t) {
            return Typeface.create(weight >= 500 ? "sans-serif-medium" : "sans-serif", Typeface.NORMAL);
        }
    }

    private void attachPressBounce(final View target) {
        target.setOnTouchListener((v, event) -> {
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                v.animate().scaleX(0.88f).scaleY(0.88f).setDuration(90).start();
            } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                v.animate().scaleX(1f).scaleY(1f).setDuration(140).start();
            }
            return false;
        });
    }

    private void launchSessionActivity() {
        if (isPreview || activeController == null) return;
        try {
            PendingIntent pi = activeController.getSessionActivity();
            if (pi != null) {
                pi.send();
            }
        } catch (Throwable ignored) {}
    }

    private void togglePlayPause() {
        if (activeController != null) {
            try {
                PlaybackState ps = activeController.getPlaybackState();
                int state = ps != null ? ps.getState() : PlaybackState.STATE_NONE;
                if (state == PlaybackState.STATE_PLAYING) {
                    activeController.getTransportControls().pause();
                } else {
                    activeController.getTransportControls().play();
                }
            } catch (Throwable ignored) {}
        } else {
            isPlayingState = !isPlayingState;
            cosBtnPlayPause.setImageDrawable(MediaVectorIcons.playPause(Color.WHITE, isPlayingState));
        }
    }

    private void launchOutputSwitcher() {
        if (onOutputSwitcherClick != null) {
            onOutputSwitcherClick.run();
            return;
        }
        try {
            Intent intent = new Intent("com.android.systemui.action.LAUNCH_MEDIA_OUTPUT_DIALOG");
            intent.setPackage("com.android.systemui");
            intent.addFlags(Intent.FLAG_RECEIVER_FOREGROUND);
            if (activeController != null) {
                intent.putExtra("package_name", activeController.getPackageName());
            }
            getContext().sendBroadcast(intent);
        } catch (Throwable ignored) {}
    }

    private String formatTime(long ms) {
        long totalSec = Math.max(0L, ms / 1000L);
        long m = totalSec / 60L;
        long s = totalSec % 60L;
        return String.format("%02d:%02d", m, s);
    }

    private int dp(float v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }

    private final class ColorOsProgressSlider extends View {
        private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint fillGlowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint thumbShadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint thumbHaloPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint thumbCorePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rect = new RectF();
        private float fraction = 0.12f;

        ColorOsProgressSlider(Context ctx) {
            super(ctx);
            trackPaint.setStyle(Paint.Style.FILL);
            trackPaint.setColor(Color.parseColor("#44FFFFFF"));

            fillGlowPaint.setStyle(Paint.Style.FILL);
            fillGlowPaint.setColor(Color.parseColor("#38FFFFFF"));

            fillPaint.setStyle(Paint.Style.FILL);
            fillPaint.setColor(Color.parseColor("#F5FFFFFF"));

            thumbShadowPaint.setStyle(Paint.Style.FILL);
            thumbShadowPaint.setColor(Color.parseColor("#2A000000"));

            thumbHaloPaint.setStyle(Paint.Style.FILL);
            thumbHaloPaint.setColor(Color.parseColor("#3CFFFFFF"));

            thumbCorePaint.setStyle(Paint.Style.FILL);
            thumbCorePaint.setColor(Color.parseColor("#FFFFFFFF"));
        }

        void setFraction(float f) {
            this.fraction = Math.max(0f, Math.min(1f, f));
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float w = getWidth();
            float h = getHeight();
            if (w <= 0 || h <= 0) return;

            float pad = dp(8);
            float trackW = Math.max(1f, w - pad * 2f);
            float cy = h / 2f;
            float trackH = dp(userSeeking ? 4.2f : 3.4f);
            float r = trackH / 2f;

            rect.set(pad, cy - r, pad + trackW, cy + r);
            canvas.drawRoundRect(rect, r, r, trackPaint);

            float thumbX = pad + trackW * fraction;
            float fillRight = Math.max(pad + r * 2f, thumbX);
            rect.set(pad - dp(1f), cy - r - dp(1f), fillRight + dp(1f), cy + r + dp(1f));
            canvas.drawRoundRect(rect, r + dp(1f), r + dp(1f), fillGlowPaint);

            rect.set(pad, cy - r, fillRight, cy + r);
            canvas.drawRoundRect(rect, r, r, fillPaint);

            float haloR = dp(userSeeking ? 12.0f : 9.0f);
            float coreR = dp(userSeeking ? 6.8f : 5.8f);
            canvas.drawCircle(thumbX, cy + dp(0.8f), coreR + dp(0.8f), thumbShadowPaint);
            canvas.drawCircle(thumbX, cy, haloR, thumbHaloPaint);
            canvas.drawCircle(thumbX, cy, coreR, thumbCorePaint);
        }

        @Override
        public boolean dispatchTouchEvent(MotionEvent event) {
            int action = event.getActionMasked();
            if (getParent() != null) {
                getParent().requestDisallowInterceptTouchEvent(
                        action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_MOVE
                );
            }
            return super.dispatchTouchEvent(event);
        }

        @Override
        public boolean onTouchEvent(MotionEvent event) {
            if (getParent() != null) {
                getParent().requestDisallowInterceptTouchEvent(true);
            }
            float w = getWidth();
            float pad = dp(8);
            float trackW = Math.max(1f, w - pad * 2f);
            float f = (event.getX() - pad) / trackW;
            f = Math.max(0f, Math.min(1f, f));

            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                case MotionEvent.ACTION_MOVE:
                    userSeeking = true;
                    setFraction(f);
                    long previewMs = (long) (f * trackDurationMs);
                    cosElapsed.setText(formatTime(previewMs));
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    userSeeking = false;
                    setFraction(f);
                    long targetMs = (long) (f * trackDurationMs);
                    if (activeController != null) {
                        try {
                            activeController.getTransportControls().seekTo(targetMs);
                        } catch (Throwable ignored) {}
                    }
                    return true;
            }
            return super.onTouchEvent(event);
        }
    }
}

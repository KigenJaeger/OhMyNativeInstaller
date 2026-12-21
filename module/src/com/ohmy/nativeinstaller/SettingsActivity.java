package com.ohmy.nativeinstaller;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * Muse-style switch panel for the core-patch options (v1.4). Built entirely from native Views
 * (no Gradle / no XML): cool blue-white / deep blue-gray palette (muted mist-blue accent),
 * surface layering via tone, large radii, spring-like motion. Switch state lives in SharedPreferences "corepatch" read by
 * CorePatchPrefs through XSharedPreferences, unchanged from v1.2.
 */
public class SettingsActivity extends Activity {
    private static final String PREFS = "corepatch";
    private static final String KEY_DOWNGRADE = "enable_downgrade";
    private static final String KEY_SIG_BYPASS = "enable_sig_bypass";
    private static final String KEY_TESTONLY = "enable_testonly_bypass";
    private static final String VERSION_LABEL = "OhMy Native Installer · v1.9";

    private SharedPreferences prefs;
    private Palette pal;
    private int revealIndex = 0;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        boolean night = (getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        pal = night ? Palette.dark() : Palette.light();
        prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        // v1.6: mirror the switches into Settings.Global so system_server can read them even
        // when LSPosed's XSharedPreferences relay returns an empty map. Opening this app also
        // refreshes LSPosed's module path after an APK upgrade.
        syncGlobal(KEY_DOWNGRADE);
        syncGlobal(KEY_SIG_BYPASS);
        syncGlobal(KEY_TESTONLY);
        revealIndex = 0;

        applyWindow();

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(pal.bg);
        scroll.setFillViewport(true);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        scroll.setVerticalScrollBarEnabled(false);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(24), dp(30), dp(24), dp(38));
        scroll.addView(root, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        // v1.9: 内容绘制到状态栏/导航栏后面，用真实的系统栏/挖孔 inset 给根布局留白，
        // 避免默认主题 ActionBar 或 targetSdk 36 强制 edge-to-edge 带来的顶部黑边/遮挡。
        scroll.setOnApplyWindowInsetsListener((v, insets) -> {
            int left, top, right, bottom;
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets bars = insets.getInsets(
                        WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                left = bars.left; top = bars.top; right = bars.right; bottom = bars.bottom;
            } else {
                left = insets.getSystemWindowInsetLeft();
                top = insets.getSystemWindowInsetTop();
                right = insets.getSystemWindowInsetRight();
                bottom = insets.getSystemWindowInsetBottom();
            }
            root.setPadding(dp(24) + left, dp(22) + top, dp(24) + right, dp(30) + bottom);
            return insets;
        });

        // ---------- header ----------
        TextView eyebrow = new TextView(this);
        eyebrow.setText("LSPOSED · 原生安装器");
        eyebrow.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        eyebrow.setLetterSpacing(0.12f);
        eyebrow.setTextColor(pal.accent);
        eyebrow.setTypeface(medium());
        root.addView(eyebrow);
        reveal(eyebrow);

        TextView title = new TextView(this);
        title.setText("核心破解开关");
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 28f);
        title.setTextColor(pal.textPrimary);
        title.setTypeface(medium());
        title.setLetterSpacing(0.01f);
        title.setPadding(0, dp(8), 0, 0);
        root.addView(title);
        reveal(title);

        TextView sub = new TextView(this);
        sub.setText("按需开启。默认全部关闭，改动在下一次安装时生效。");
        sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f);
        sub.setTextColor(pal.textSecondary);
        sub.setLineSpacing(0, 1.55f);
        sub.setPadding(0, dp(10), 0, 0);
        root.addView(sub);
        reveal(sub);

        // ---------- hint card ----------
        LinearLayout hintCard = surfaceCard(dp(24), dp(18));
        LinearLayout hintRow = new LinearLayout(this);
        hintRow.setOrientation(LinearLayout.HORIZONTAL);
        hintCard.addView(hintRow);

        View dot = new View(this);
        GradientDrawable dotBg = new GradientDrawable();
        dotBg.setShape(GradientDrawable.OVAL);
        dotBg.setColor(pal.accent);
        dot.setBackground(dotBg);
        LinearLayout.LayoutParams dotLp = new LinearLayout.LayoutParams(dp(8), dp(8));
        dotLp.topMargin = dp(7);
        dotLp.rightMargin = dp(10);
        hintRow.addView(dot, dotLp);

        TextView hint = new TextView(this);
        hint.setText("降级与换签需在 LSPosed 中为本模块勾选「系统框架」并重启后才会生效。应用内无法直接检测 system_server 的注入状态，请以 LSPosed 日志为准。");
        hint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        hint.setTextColor(pal.textSecondary);
        hint.setLineSpacing(0, 1.55f);
        hintRow.addView(hint, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        addBlock(root, hintCard, dp(22));
        reveal(hintCard);

        // ---------- switches ----------
        root.addView(sectionLabel("安装器开关"));
        reveal(getChildAt(root, root.getChildCount() - 1));

        LinearLayout cardDowngrade = buildSwitchCard(
                KEY_DOWNGRADE, 0,
                "允许降级安装",
                "versionCode 更低的安装包也可以覆盖当前已装版本。",
                "风险：旧版可能读不动新版数据；降级后需重新升级才能回到新功能。");
        addBlock(root, cardDowngrade, dp(14));
        reveal(cardDowngrade);

        LinearLayout cardSig = buildSwitchCard(
                KEY_SIG_BYPASS, 1,
                "允许不同签名覆盖安装",
                "不同签名的同包名应用可覆盖安装并保留旧数据。",
                "风险：旧签名对应的 Keystore、账号与签名权限可能失效；官方商店之后可能无法直接更新。");
        addBlock(root, cardSig, dp(14));
        reveal(cardSig);

        LinearLayout cardTestOnly = buildSwitchCard(
                KEY_TESTONLY, 2,
                "testOnly 绕过（占位）",
                "为后续版本预留的选项，v1.4 暂不生效。",
                "提示：当前打开此开关不会改变任何安装校验行为。");
        addBlock(root, cardTestOnly, dp(14));
        reveal(cardTestOnly);

        // ---------- protection list ----------
        root.addView(sectionLabel("永不绕过的保护名单"));
        reveal(getChildAt(root, root.getChildCount() - 1));

        LinearLayout protectCard = surfaceCard(dp(24), dp(18));
        TextView prefixes = new TextView(this);
        prefixes.setText("android · com.android.*\ncom.motorola.* · com.lenovo.* · com.zui.*\ncom.google.* · com.qualcomm.*");
        prefixes.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f);
        prefixes.setTextColor(pal.accent);
        prefixes.setTypeface(medium());
        prefixes.setLineSpacing(0, 1.6f);
        protectCard.addView(prefixes);

        TextView protectNote = new TextView(this);
        protectNote.setText("共享 uid 的应用不绕过；包名无法识别时按受保护处理。以上保护对降级与换签同时生效。");
        protectNote.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        protectNote.setTextColor(pal.textSecondary);
        protectNote.setLineSpacing(0, 1.55f);
        protectNote.setPadding(0, dp(12), 0, 0);
        protectCard.addView(protectNote);
        addBlock(root, protectCard, dp(12));
        reveal(protectCard);

        // ---------- rollback card ----------
        LinearLayout rollbackCard = surfaceCard(dp(24), dp(18));
        TextView rbTitle = new TextView(this);
        rbTitle.setText("恢复与回滚");
        rbTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f);
        rbTitle.setTextColor(pal.textPrimary);
        rbTitle.setTypeface(medium());
        rollbackCard.addView(rbTitle);

        TextView rbBody = new TextView(this);
        rbBody.setText("关掉对应开关，下一次安装即恢复默认校验。若出现异常：在 LSPosed 中停用本模块（或电脑执行 scripts/rollback-v1.2.sh disable-lsposed）后重启，即可恢复系统默认行为。");
        rbBody.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        rbBody.setTextColor(pal.textSecondary);
        rbBody.setLineSpacing(0, 1.55f);
        rbBody.setPadding(0, dp(8), 0, 0);
        rollbackCard.addView(rbBody);
        addBlock(root, rollbackCard, dp(14));
        reveal(rollbackCard);

        // ---------- footer ----------
        TextView footer = new TextView(this);
        footer.setText(VERSION_LABEL);
        footer.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        footer.setTextColor(pal.textTertiary);
        footer.setGravity(Gravity.CENTER_HORIZONTAL);
        LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        flp.topMargin = dp(30);
        root.addView(footer, flp);
        reveal(footer);

        setContentView(scroll);
    }

    private void applyWindow() {
        Window w = getWindow();
        w.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
        w.clearFlags(WindowManager.LayoutParams.FLAG_TRANSLUCENT_STATUS
                | WindowManager.LayoutParams.FLAG_TRANSLUCENT_NAVIGATION);
        w.setBackgroundDrawable(new ColorDrawable(pal.bg));
        // 透明状态栏/导航栏，把底色交给内容区绘制（Android 15+ targetSdk 36 本身也已强制 edge-to-edge）。
        w.setStatusBarColor(Color.TRANSPARENT);
        w.setNavigationBarColor(Color.TRANSPARENT);
        View decor = w.getDecorView();
        decor.setBackgroundColor(pal.bg);
        if (Build.VERSION.SDK_INT >= 30) {
            w.setDecorFitsSystemWindows(false);
            WindowInsetsController c = w.getInsetsController();
            if (c != null) {
                int mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                        | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                c.setSystemBarsAppearance(pal.dark ? 0 : mask, mask);
            }
        } else {
            int flags = View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                    | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION;
            if (!pal.dark) {
                flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
                flags |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
            }
            decor.setSystemUiVisibility(flags);
        }
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        recreate();
    }

    private void reveal(View v) {
        final int idx = revealIndex++;
        v.setAlpha(0f);
        v.setTranslationY(dp(14));
        v.animate()
                .alpha(1f)
                .translationY(0f)
                .setStartDelay(40L + idx * 45L)
                .setDuration(380L)
                .setInterpolator(new OvershootInterpolator(0.8f))
                .start();
    }

    private TextView sectionLabel(String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        tv.setLetterSpacing(0.06f);
        tv.setTextColor(pal.textSecondary);
        tv.setTypeface(medium());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(28);
        lp.bottomMargin = dp(12);
        tv.setLayoutParams(lp);
        return tv;
    }

    private void addBlock(LinearLayout root, View v, int topMargin) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = topMargin;
        root.addView(v, lp);
    }

    private LinearLayout surfaceCard(int radius, int padding) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(pal.surface);
        bg.setCornerRadius(radius);
        card.setBackground(bg);
        card.setPadding(padding, padding, padding, padding);
        return card;
    }

    private LinearLayout buildSwitchCard(final String key, final int iconType,
                                         String titleText, String descText, String riskText) {
        final boolean initial = prefs.getBoolean(key, false);
        final CardView card = new CardView(this, pal);

        // top row: icon + title/code + toggle
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        card.addView(top, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LineIconView icon = new LineIconView(this, pal, iconType);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(dp(44), dp(44));
        top.addView(icon, ilp);

        LinearLayout titleCol = new LinearLayout(this);
        titleCol.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams tclp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tclp.leftMargin = dp(14);
        tclp.rightMargin = dp(10);
        top.addView(titleCol, tclp);

        TextView title = new TextView(this);
        title.setText(titleText);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f);
        title.setTextColor(pal.textPrimary);
        title.setTypeface(medium());
        titleCol.addView(title);

        TextView code = new TextView(this);
        code.setText(key);
        code.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        code.setTextColor(pal.textTertiary);
        code.setPadding(0, dp(3), 0, 0);
        titleCol.addView(code);

        final ToggleView toggle = new ToggleView(this, pal);
        toggle.setChecked(initial, false);
        top.addView(toggle, new LinearLayout.LayoutParams(dp(52), dp(32)));

        // description + risk
        TextView desc = new TextView(this);
        desc.setText(descText);
        desc.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f);
        desc.setTextColor(pal.textSecondary);
        desc.setLineSpacing(0, 1.55f);
        desc.setPadding(0, dp(14), 0, 0);
        card.addView(desc);

        TextView risk = new TextView(this);
        risk.setText(riskText);
        risk.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        risk.setTextColor(pal.textTertiary);
        risk.setLineSpacing(0, 1.5f);
        risk.setPadding(0, dp(6), 0, 0);
        card.addView(risk);

        card.setActive(initial);
        card.setOnClickListener(new ToggleClickListener(key, toggle, card, prefs));
        return card;
    }

    private static Typeface medium() {
        return Typeface.create("sans-serif-medium", Typeface.NORMAL);
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }

    // ------------------------------------------------------------------ click
    private static final class ToggleClickListener implements View.OnClickListener {
        private final String key;
        private final ToggleView toggle;
        private final CardView card;
        private final SharedPreferences prefs;

        ToggleClickListener(String key, ToggleView toggle, CardView card, SharedPreferences prefs) {
            this.key = key;
            this.toggle = toggle;
            this.card = card;
            this.prefs = prefs;
        }

        @Override
        public void onClick(View v) {
            boolean next = !prefs.getBoolean(key, false);
            prefs.edit().putBoolean(key, next).apply();
            SettingsActivity.writeGlobal(v.getContext(), key, next);
            toggle.setChecked(next, true);
            card.setActive(next);
            v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
        }
    }

    private void syncGlobal(String key) {
        writeGlobal(this, key, prefs.getBoolean(key, false));
    }

    static void writeGlobal(android.content.Context ctx, String key, boolean value) {
        try {
            Settings.Global.putInt(ctx.getContentResolver(), CorePatchPrefs.globalKey(key), value ? 1 : 0);
        } catch (Throwable ignored) {
            // Missing WRITE_SECURE_SETTINGS: fallback XSharedPreferences path still applies.
        }
    }

    // ------------------------------------------------------------------ palette
    static final class Palette {
        int bg, surface, accent, accentSoft, textPrimary, textSecondary, textTertiary;
        int trackOff, thumbOff, thumbOn;
        boolean dark;

        static Palette light() {
            Palette p = new Palette();
            p.dark = false;
            p.bg = Color.parseColor("#F3F6FA");
            p.surface = Color.parseColor("#E6EDF6");
            p.accent = Color.parseColor("#3F6588");
            p.accentSoft = Color.parseColor("#D6E3F1");
            p.textPrimary = Color.parseColor("#1F2A36");
            p.textSecondary = Color.parseColor("#526273");
            p.textTertiary = Color.parseColor("#7C8B9C");
            p.trackOff = Color.parseColor("#C9D8E8");
            p.thumbOff = Color.parseColor("#F3F6FA");
            p.thumbOn = Color.parseColor("#F5F9FD");
            return p;
        }

        static Palette dark() {
            Palette p = new Palette();
            p.dark = true;
            p.bg = Color.parseColor("#151B24");
            p.surface = Color.parseColor("#212B3A");
            p.accent = Color.parseColor("#8FB4D9");
            p.accentSoft = Color.parseColor("#2C3D52");
            p.textPrimary = Color.parseColor("#E6EDF4");
            p.textSecondary = Color.parseColor("#A3B3C6");
            p.textTertiary = Color.parseColor("#7A8BA0");
            p.trackOff = Color.parseColor("#2E3B4D");
            p.thumbOff = Color.parseColor("#DCE6F2");
            p.thumbOn = Color.parseColor("#F2F7FC");
            return p;
        }
    }

    // ------------------------------------------------------------------ card with press spring
    static final class CardView extends LinearLayout implements View.OnTouchListener {
        private final Palette pal;

        CardView(android.content.Context ctx, Palette pal) {
            super(ctx);
            this.pal = pal;
            setOrientation(LinearLayout.VERTICAL);
            setPadding(dp(20), dp(20), dp(20), dp(20));
            setClickable(true);
            setFocusable(true);
            setOnTouchListener(this);
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(pal.surface);
            bg.setCornerRadius(dp(24));
            setBackground(bg);
        }

        void setActive(boolean active) {
            GradientDrawable bg = (GradientDrawable) getBackground();
            bg.setColor(active ? blend(pal.surface, pal.accentSoft, 0.42f) : pal.surface);
        }

        @Override
        public boolean onTouch(View v, MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    animate().scaleX(0.97f).scaleY(0.97f)
                            .setDuration(130L)
                            .setInterpolator(new DecelerateInterpolator())
                            .start();
                    v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                    break;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    animate().scaleX(1f).scaleY(1f)
                            .setDuration(240L)
                            .setInterpolator(new OvershootInterpolator(0.85f))
                            .start();
                    break;
                default:
                    break;
            }
            return false;
        }

        private int dp(int v) {
            return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
        }
    }

    // ------------------------------------------------------------------ toggle
    static final class ToggleView extends View implements ValueAnimator.AnimatorUpdateListener {
        private final Palette pal;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private boolean checked;
        private float progress;
        private ValueAnimator anim;

        ToggleView(android.content.Context ctx, Palette pal) {
            super(ctx);
            this.pal = pal;
            setLayerType(View.LAYER_TYPE_HARDWARE, null);
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            setMeasuredDimension(dp(52), dp(32));
        }

        void setChecked(boolean value, boolean animate) {
            this.checked = value;
            float target = value ? 1f : 0f;
            if (anim != null) {
                anim.cancel();
                anim = null;
            }
            if (!animate) {
                progress = target;
                invalidate();
                return;
            }
            anim = ValueAnimator.ofFloat(progress, target);
            anim.setDuration(230L);
            anim.setInterpolator(new OvershootInterpolator(0.9f));
            anim.addUpdateListener(this);
            anim.start();
        }

        @Override
        public void onAnimationUpdate(ValueAnimator a) {
            progress = (Float) a.getAnimatedValue();
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float w = getWidth();
            float h = getHeight();
            float r = h / 2f;
            float t = clamp01(progress);
            float radius = r - dp(3);
            float cx = r + (w - 2f * r) * progress;
            float cy = r;

            paint.setColor(blend(pal.trackOff, pal.accent, t));
            paint.setStyle(Paint.Style.FILL);
            canvas.drawRoundRect(0f, 0f, w, h, r, r, paint);

            paint.setColor(blend(pal.thumbOff, pal.thumbOn, t));
            canvas.drawCircle(cx, cy, radius, paint);
        }

        @Override
        protected void onDetachedFromWindow() {
            if (anim != null) {
                anim.cancel();
                anim = null;
            }
            super.onDetachedFromWindow();
        }

        private int dp(int v) {
            return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
        }
    }

    // ------------------------------------------------------------------ line icon
    static final class LineIconView extends View {
        static final int ICON_DOWNGRADE = 0;
        static final int ICON_SHIELD = 1;
        static final int ICON_FLASK = 2;

        private final Palette pal;
        private final int type;
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();

        LineIconView(android.content.Context ctx, Palette pal, int type) {
            super(ctx);
            this.pal = pal;
            this.type = type;
            stroke.setColor(pal.accent);
            stroke.setStyle(Paint.Style.STROKE);
            stroke.setStrokeCap(Paint.Cap.ROUND);
            stroke.setStrokeJoin(Paint.Join.ROUND);
            fill.setColor(pal.accentSoft);
            fill.setStyle(Paint.Style.FILL);
        }

        @Override
        protected void onDraw(Canvas c) {
            float s = getWidth();
            float pad = dp(3);
            float rad = dp(14);
            c.drawRoundRect(pad, pad, s - pad, s - pad, rad, rad, fill);

            float sw = dp(2);
            stroke.setStrokeWidth(sw);
            float cx = s / 2f;
            float cy = s / 2f;
            float u = s / 44f;
            path.reset();

            if (type == ICON_DOWNGRADE) {
                // arrow down into a tray
                c.drawLine(cx, cy - 10 * u, cx, cy + 4 * u, stroke);
                c.drawLine(cx - 5.5f * u, cy - 1.5f * u, cx, cy + 4 * u, stroke);
                c.drawLine(cx + 5.5f * u, cy - 1.5f * u, cx, cy + 4 * u, stroke);
                c.drawLine(cx - 9 * u, cy + 10 * u, cx + 9 * u, cy + 10 * u, stroke);
            } else if (type == ICON_SHIELD) {
                path.moveTo(cx, cy - 11 * u);
                path.lineTo(cx + 9 * u, cy - 7 * u);
                path.lineTo(cx + 9 * u, cy + 1 * u);
                path.quadTo(cx + 9 * u, cy + 8.5f * u, cx, cy + 11.5f * u);
                path.quadTo(cx - 9 * u, cy + 8.5f * u, cx - 9 * u, cy + 1 * u);
                path.lineTo(cx - 9 * u, cy - 7 * u);
                path.close();
                c.drawPath(path, stroke);
                c.drawLine(cx - 4.2f * u, cy + 0.5f * u, cx - 1.2f * u, cy + 3.5f * u, stroke);
                c.drawLine(cx - 1.2f * u, cy + 3.5f * u, cx + 4.8f * u, cy - 2.8f * u, stroke);
            } else {
                // flask
                c.drawLine(cx - 3.6f * u, cy - 10 * u, cx + 3.6f * u, cy - 10 * u, stroke);
                path.moveTo(cx - 3.6f * u, cy - 9 * u);
                path.lineTo(cx - 3.6f * u, cy - 2f * u);
                path.lineTo(cx - 8.6f * u, cy + 6.6f * u);
                path.quadTo(cx - 10f * u, cy + 9.6f * u, cx - 6.4f * u, cy + 9.6f * u);
                path.lineTo(cx + 6.4f * u, cy + 9.6f * u);
                path.quadTo(cx + 10f * u, cy + 9.6f * u, cx + 8.6f * u, cy + 6.6f * u);
                path.lineTo(cx + 3.6f * u, cy - 2f * u);
                path.lineTo(cx + 3.6f * u, cy - 9 * u);
                c.drawPath(path, stroke);
                c.drawLine(cx - 6f * u, cy + 4.5f * u, cx + 6f * u, cy + 4.5f * u, stroke);
            }
        }

        private int dp(int v) {
            return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
        }
    }

    // ------------------------------------------------------------------ helpers
    static int blend(int c1, int c2, float t) {
        t = clamp01(t);
        int a = (int) (Color.alpha(c1) + (Color.alpha(c2) - Color.alpha(c1)) * t);
        int r = (int) (Color.red(c1) + (Color.red(c2) - Color.red(c1)) * t);
        int g = (int) (Color.green(c1) + (Color.green(c2) - Color.green(c1)) * t);
        int b = (int) (Color.blue(c1) + (Color.blue(c2) - Color.blue(c1)) * t);
        return Color.argb(a, r, g, b);
    }

    static float clamp01(float v) {
        return v < 0f ? 0f : (v > 1f ? 1f : v);
    }

    private static View getChildAt(LinearLayout parent, int index) {
        return parent.getChildAt(index);
    }
}

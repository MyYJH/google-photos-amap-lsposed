package io.github.myyjh.photosamap;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** Installation notes and compatibility summary. The module itself has no runtime settings. */
public final class SettingsActivity extends Activity {
    private static final int BG = 0xFFF4F6FB;
    private static final int INK = 0xFF182033;
    private static final int MUTED = 0xFF647084;
    private static final int BRAND = 0xFF1769E0;
    private static final int BORDER = 0xFFE3E8F1;

    private float d;

    private int dp(float v) {
        return Math.round(v * d);
    }

    private TextView text(String value, float sp, int color, boolean bold) {
        TextView v = new TextView(this);
        v.setText(value);
        v.setTextSize(sp);
        v.setTextColor(color);
        v.setLineSpacing(0f, 1.14f);
        if (bold) v.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        return v;
    }

    private LinearLayout card() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(dp(18), dp(16), dp(18), dp(16));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.WHITE);
        bg.setCornerRadius(dp(18));
        bg.setStroke(dp(1), BORDER);
        c.setBackground(bg);
        c.setElevation(dp(1));
        return c;
    }

    private void addWithTop(LinearLayout parent, View child, int top) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(top);
        parent.addView(child, lp);
    }

    private void sectionTitle(LinearLayout root, String title) {
        TextView t = text(title, 12.5f, BRAND, true);
        t.setLetterSpacing(0.08f);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(20);
        lp.bottomMargin = dp(8);
        lp.leftMargin = dp(4);
        root.addView(t, lp);
    }

    private void step(LinearLayout card, int number, String title, String detail) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.TOP);
        TextView num = text(String.valueOf(number), 11.5f, Color.WHITE, true);
        num.setGravity(Gravity.CENTER);
        GradientDrawable bubble = new GradientDrawable();
        bubble.setShape(GradientDrawable.OVAL);
        bubble.setColor(BRAND);
        num.setBackground(bubble);
        LinearLayout.LayoutParams np = new LinearLayout.LayoutParams(dp(24), dp(24));
        np.topMargin = dp(1);
        np.rightMargin = dp(11);
        row.addView(num, np);

        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.addView(text(title, 15f, INK, true));
        TextView sub = text(detail, 12.5f, MUTED, false);
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sp.topMargin = dp(3);
        body.addView(sub, sp);
        row.addView(body, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        if (number > 1) rp.topMargin = dp(15);
        card.addView(row, rp);
    }

    private void bullet(LinearLayout card, String title, String detail) {
        LinearLayout block = new LinearLayout(this);
        block.setOrientation(LinearLayout.VERTICAL);
        block.addView(text(title, 14f, INK, true));
        TextView sub = text(detail, 12.5f, MUTED, false);
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sp.topMargin = dp(2);
        block.addView(sub, sp);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        if (card.getChildCount() > 0) lp.topMargin = dp(13);
        card.addView(block, lp);
    }

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        d = getResources().getDisplayMetrics().density;
        Window w = getWindow();
        w.setStatusBarColor(BG);
        w.setNavigationBarColor(BG);
        if (Build.VERSION.SDK_INT >= 23) {
            w.getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
        }

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(BG);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(18), dp(16), dp(18), dp(34));
        scroll.addView(root, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // Header
        LinearLayout hero = new LinearLayout(this);
        hero.setOrientation(LinearLayout.VERTICAL);
        hero.setPadding(dp(22), dp(23), dp(22), dp(24));
        GradientDrawable heroBg = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{0xFF0B3A8C, 0xFF1769E0});
        heroBg.setCornerRadius(dp(24));
        hero.setBackground(heroBg);
        hero.setElevation(dp(2));
        TextView kicker = text("GOOGLE PHOTOS  ·  MAP OVERLAY", 10f, 0xCCFFFFFF, true);
        kicker.setLetterSpacing(0.16f);
        hero.addView(kicker);
        TextView title = text("Google 相册位置地图", 26f, Color.WHITE, true);
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tp.topMargin = dp(8);
        hero.addView(title, tp);
        TextView sub = text("为 Google 相册的照片位置界面提供高德地图显示", 13f, 0xD9FFFFFF, false);
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sp.topMargin = dp(5);
        hero.addView(sub, sp);
        String ver = "v1.0.0 · 实验版";
        try {
            String vn = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
            if (vn != null) ver = "v" + vn + " · 实验版";
        } catch (Throwable ignored) {}
        TextView version = text(ver, 11.5f, 0xD9FFFFFF, false);
        LinearLayout.LayoutParams vp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        vp.topMargin = dp(15);
        hero.addView(version, vp);
        root.addView(hero, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // Steps
        sectionTitle(root, "开始使用");
        LinearLayout steps = card();
        step(steps, 1, "在 LSPosed / Vector 中启用模块", "打开模块列表，启用「Google 相册位置地图」。");
        step(steps, 2, "作用域已固定为 Google 相册", "模块声明 staticScope，管理器里只允许 Google 相册（com.google.android.apps.photos）作为作用域，无需手动勾选。");
        step(steps, 3, "强行停止 Google 相册，再重新打开", "在系统应用信息里点「强行停止」；或在最近任务中划掉 Google 相册。");
        step(steps, 4, "进入地图页", "Google 相册 → 合集 → 位置 → 你的地图。地图加载后，用原手势平移和缩放。");
        addWithTop(root, steps, 0);

        // Compatibility
        sectionTitle(root, "本次适配");
        LinearLayout compat = card();
        bullet(compat, "Google 相册 8.4.0.1038368332", "安装包版本代码 52841751，targetSdk 37");
        bullet(compat, "Android 17（API 37）· Pixel 10 Pro", "当前模块的 Hook 名称来自这台设备上安装的 Google 相册 APK。");
        bullet(compat, "Vector v2.2 / libxposed API 102", "使用现代 libxposed API 与 staticScope 固定作用域；若 Google 相册升级，地图内部类名可能变化。");
        addWithTop(root, compat, 0);

        // How it works
        sectionTitle(root, "它是怎么工作的");
        LinearLayout about = card();
        TextView body = text("模块在 Google 相册地图页上叠加一层高德瓦片画布，并读取原地图的相机位置重新绘制照片标记。"
                + "地图来自高德标准道路瓦片，不需要高德开放平台 API Key。"
                + "接管后会把底层 GoogleMap 切到 MAP_TYPE_NONE，避免继续加载 Google 地图瓦片。", 13.5f, INK, false);
        body.setLineSpacing(0f, 1.25f);
        about.addView(body);
        TextView note = text("照片经纬度会从 WGS-84 转换为 GCJ-02，以与高德地图对齐。Google 相册的照片、账号和备份仍由原应用处理。",
                12.5f, MUTED, false);
        LinearLayout.LayoutParams np = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        np.topMargin = dp(10);
        about.addView(note, np);
        addWithTop(root, about, 0);

        // Limitations
        sectionTitle(root, "已知限制");
        LinearLayout limits = card();
        bullet(limits, "地图替换，不是把 Google 地图 SDK 整个替换成高德 SDK",
                "Google 相册的地图接口经过混淆，直接替换 SDK 不可行。本模块保留原地图控件负责手势与相机，只重绘地图和照片点。");
        bullet(limits, "点击照片标记仍可能命中原来的 Google 标记", "如发现点击位置不准，可先用列表浏览照片；这一点会在后续版本改进。");
        bullet(limits, "需要联网加载高德瓦片", "首次打开会逐块下载；网络慢时先显示浅色底和照片点，图块随后补齐。");
        bullet(limits, "省流量只停止 Google 地图瓦片", "Google 相册用于照片、标记和账号的数据请求仍会联网，并非完全离线。");
        addWithTop(root, limits, 0);

        TextView foot = text("本模块不是 Google 或高德官方产品。仅供个人设备上的兼容性实验使用。", 11.5f, 0xFF8993A5, false);
        LinearLayout.LayoutParams fp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        fp.topMargin = dp(20);
        fp.leftMargin = dp(6);
        fp.rightMargin = dp(6);
        root.addView(foot, fp);

        setContentView(scroll);
    }
}

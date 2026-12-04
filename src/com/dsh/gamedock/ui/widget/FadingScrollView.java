package com.dsh.gamedock.ui.widget;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.widget.ScrollView;

import com.dsh.gamedock.ui.Ui;
import com.dsh.gamedock.ui.theme.Theme;

/**
 * 统一的可滚动页面容器：内容被上下边缘裁掉时，用页面底色渐变做渐隐。
 *
 * <p>全局规则：所有纵向滚动页面都用这个容器，不要再直接 {@code new ScrollView}。
 * 到顶/到底时保留一层很浅的渐隐，滚动后加深；shader 按状态缓存，不每次绘制都 new。</p>
 */
public final class FadingScrollView extends ScrollView {

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final int topFull;
    private final int bottomFull;
    private final int edgeIdle;
    private final int surface;

    private Shader topShader;
    private Shader bottomShader;
    private int shaderWidth;
    private int shaderHeight;
    private boolean shaderCanUp;
    private boolean shaderCanDown;

    public FadingScrollView(Context context, Theme theme) {
        super(context);
        this.surface = theme.surface;
        this.topFull = Ui.dp(context, 28);
        this.bottomFull = Ui.dp(context, 30);
        this.edgeIdle = Ui.dp(context, 18);
        setVerticalScrollBarEnabled(false);
        setClipToPadding(false);
    }

    @Override
    protected void dispatchDraw(Canvas canvas) {
        super.dispatchDraw(canvas);
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;

        boolean canUp = canScrollVertically(-1);
        boolean canDown = canScrollVertically(1);
        if (w != shaderWidth || h != shaderHeight || canUp != shaderCanUp || canDown != shaderCanDown) {
            shaderWidth = w;
            shaderHeight = h;
            shaderCanUp = canUp;
            shaderCanDown = canDown;
            int topH = canUp ? topFull : edgeIdle;
            int bottomH = canDown ? bottomFull : edgeIdle;
            topShader = new LinearGradient(0, 0, 0, topH,
                    new int[]{surface, surface & 0x00FFFFFF},
                    new float[]{0f, 1f}, Shader.TileMode.CLAMP);
            bottomShader = new LinearGradient(0, h - bottomH, 0, h,
                    new int[]{surface & 0x00FFFFFF, surface},
                    new float[]{0f, 1f}, Shader.TileMode.CLAMP);
        }

        paint.setShader(topShader);
        rect.set(0, 0, w, canUp ? topFull : edgeIdle);
        canvas.drawRect(rect, paint);

        paint.setShader(bottomShader);
        rect.set(0, h - (canDown ? bottomFull : edgeIdle), w, h);
        canvas.drawRect(rect, paint);
    }

    @Override
    protected void onScrollChanged(int l, int t, int oldl, int oldt) {
        super.onScrollChanged(l, t, oldl, oldt);
        // 滚动状态变化时重算渐变高度（到顶/到底收成浅边）。
        shaderCanUp = !canScrollVertically(-1);
        shaderCanDown = !canScrollVertically(1);
        invalidate();
    }
}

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
 * 只有真的还能继续往上/往下滚时才画对应渐变，顶部/底部到边时不会糊住内容。</p>
 */
public final class FadingScrollView extends ScrollView {

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final int topFade;
    private final int bottomFade;
    private final int surface;

    public FadingScrollView(Context context, Theme theme) {
        super(context);
        this.surface = theme.surface;
        this.topFade = Ui.dp(context, 18);
        this.bottomFade = Ui.dp(context, 22);
        setVerticalScrollBarEnabled(false);
        setClipToPadding(false);
    }

    @Override
    protected void dispatchDraw(Canvas canvas) {
        super.dispatchDraw(canvas);
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;
        int scrollY = getScrollY();
        if (canScrollVertically(-1)) {
            paint.setShader(new LinearGradient(0, 0, 0, topFade,
                    new int[]{surface, surface & 0x00FFFFFF},
                    new float[]{0f, 1f}, Shader.TileMode.CLAMP));
            rect.set(0, 0, w, topFade);
            canvas.drawRect(rect, paint);
        }
        if (canScrollVertically(1)) {
            paint.setShader(new LinearGradient(0, h - bottomFade, 0, h,
                    new int[]{surface & 0x00FFFFFF, surface},
                    new float[]{0f, 1f}, Shader.TileMode.CLAMP));
            rect.set(0, h - bottomFade, w, h);
            canvas.drawRect(rect, paint);
        }
    }

    @Override
    protected void onScrollChanged(int l, int t, int oldl, int oldt) {
        super.onScrollChanged(l, t, oldl, oldt);
        // 滚到顶/底时渐变要立刻消失，不依赖下一次内容重绘。
        invalidate();
    }
}

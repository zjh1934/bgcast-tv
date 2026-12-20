package com.bgcast.tv;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;

/** 画在视频上面的"假鼠标指针"：电视遥控器的方向键移动它，确定键点击。 */
final class CursorView extends View {
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path arrow = new Path();
    private final float dp;
    private float x;
    private float y;
    private boolean shown;
    private long pulseAt;

    CursorView(Context c) {
        super(c);
        dp = c.getResources().getDisplayMetrics().density;
        fill.setColor(0xFFFFFFFF);
        fill.setStyle(Paint.Style.FILL);
        stroke.setColor(0xFF000000);
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeWidth(2f * dp);
        stroke.setStrokeJoin(Paint.Join.ROUND);
        ring.setColor(0xFF7CF5C4);
        ring.setStyle(Paint.Style.STROKE);
        ring.setStrokeWidth(3f * dp);
        // 箭头，尖端在 (0,0)
        arrow.moveTo(0f, 0f);
        arrow.lineTo(0f, 26f * dp);
        arrow.lineTo(6.5f * dp, 20.5f * dp);
        arrow.lineTo(11.5f * dp, 31f * dp);
        arrow.lineTo(16f * dp, 29f * dp);
        arrow.lineTo(11f * dp, 19f * dp);
        arrow.lineTo(19f * dp, 19f * dp);
        arrow.close();
        setWillNotDraw(false);
    }

    void setShown(boolean v) {
        if (shown != v) {
            shown = v;
            invalidate();
        }
    }

    void moveTo(float px, float py) {
        x = px;
        y = py;
        invalidate();
    }

    /** 点击时的一圈涟漪。 */
    void pulse() {
        pulseAt = System.currentTimeMillis();
        invalidate();
    }

    @Override
    protected void onDraw(Canvas c) {
        if (!shown) {
            return;
        }
        long dt = System.currentTimeMillis() - pulseAt;
        if (dt < 300) {
            float t = dt / 300f;
            ring.setAlpha((int) (255 * (1f - t)));
            c.drawCircle(x, y, (6f + 26f * t) * dp, ring);
            postInvalidateDelayed(16);
        }
        c.save();
        c.translate(x, y);
        c.drawPath(arrow, fill);
        c.drawPath(arrow, stroke);
        c.restore();
    }
}

package edu.hitsz.aircraftwar.android.online;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.SurfaceHolder;
import android.view.SurfaceView;

import java.util.List;
import java.util.concurrent.TimeUnit;

import edu.hitsz.aircraftwar.android.render.FieldTransform;
import edu.hitsz.aircraftwar.android.render.SpriteCache;
import edu.hitsz.aircraftwar.core.entity.EntityKind;

/**
 * 双人共享战场的渲染视图（实验五）。
 *
 * <p>和服务端的约定：STATE 里每帧都是**完整实体列表**，客户端只负责画，不做任何战斗计算；
 * 掉线重连后以首帧为准重建画面（BattleLink 已经做了旧帧过滤）。
 *
 * <p>输入只有两种：
 * <ul>
 *   <li>左半屏按住拖动 → 摇杆方向 {@code (axisX, axisY) ∈ [-1,1]}，松手发 (0,0)；</li>
 *   <li>右下角按钮 → 冲刺 {@code DASH}。</li>
 * </ul>
 */
public final class OnlineBattleView extends SurfaceView implements SurfaceHolder.Callback, Runnable {

    public interface Controller {
        void move(float axisX, float axisY);

        void dash();
    }

    private static final float DASH_SIZE = 92f;
    private static final float DASH_MARGIN = 12f;
    private static final float STICK_RADIUS = 70f;   // 摇杆满量程（像素）

    private final Controller controller;
    private final String myPlayerId;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint barBg = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint barFg = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF dst = new RectF();
    private final RectF barRect = new RectF();
    private final RectF dashButton = new RectF();

    private SpriteCache sprites;
    private Thread thread;
    private volatile boolean running;
    private volatile BattleFrame frame;

    private float stickBaseX, stickBaseY, stickX, stickY;
    private boolean stickDown;
    private boolean dashGesture;
    private float lastSentX = Float.NaN, lastSentY = Float.NaN;
    private long lastSentAt;

    public OnlineBattleView(Context context, String myPlayerId, Controller controller) {
        super(context);
        this.myPlayerId = myPlayerId;
        this.controller = controller;
        textPaint.setColor(Color.WHITE);
        textPaint.setTextSize(16f);
        barBg.setColor(0x88000000);
        barFg.setColor(0xFFE53935);
        getHolder().addCallback(this);
        setFocusable(true);
    }

    /** 主线程收到 STATE 后调用。 */
    public void setFrame(BattleFrame newFrame) {
        this.frame = newFrame;
        invalidate();
    }

    // ---------------------------------------------------------- Surface 生命周期

    @Override
    public void surfaceCreated(SurfaceHolder holder) {
        if (sprites == null) {
            sprites = new SpriteCache(getResources());
        }
        running = true;
        thread = new Thread(this, "online-battle-render");
        thread.start();
    }

    @Override
    public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {
    }

    @Override
    public void surfaceDestroyed(SurfaceHolder holder) {
        stopThread();
    }

    private void stopThread() {
        running = false;
        Thread t = thread;
        thread = null;
        if (t != null) {
            t.interrupt();
            try {
                t.join(500);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    public void release() {
        stopThread();
        if (sprites != null) {
            sprites.recycle();
            sprites = null;
        }
    }

    /** 渲染线程：约 60Hz 重画最新快照。逻辑由服务端推进，这里不 sleep 40ms。 */
    @Override
    public void run() {
        final long frameNanos = TimeUnit.MILLISECONDS.toNanos(16);
        long next = System.nanoTime();
        while (running) {
            BattleFrame f = frame;
            if (f != null) {
                drawFrame(f);
            }
            next += frameNanos;
            long now = System.nanoTime();
            if (next < now) {
                next = now + frameNanos;
            }
            try {
                TimeUnit.NANOSECONDS.sleep(Math.max(1, next - now));
            } catch (InterruptedException stopped) {
                Thread.currentThread().interrupt();
                break;
            }
        }
    }

    // ---------------------------------------------------------- 绘制

    private void drawFrame(BattleFrame f) {
        SurfaceHolder holder = getHolder();
        Canvas canvas = null;
        try {
            canvas = holder.lockCanvas();
            if (canvas == null) {
                return;
            }
            paintField(canvas, f);
        } finally {
            if (canvas != null) {
                holder.unlockCanvasAndPost(canvas);
            }
        }
    }

    private void paintField(Canvas canvas, BattleFrame f) {
        int w = f.fieldWidth > 0 ? f.fieldWidth : 512;
        int h = f.fieldHeight > 0 ? f.fieldHeight : 768;
        FieldTransform t = new FieldTransform(canvas.getWidth(), canvas.getHeight());

        canvas.drawColor(Color.BLACK);
        int saved = canvas.save();
        try {
            canvas.translate(t.left(), t.top());
            canvas.scale(t.scale(), t.scale());
            canvas.clipRect(0, 0, w, h);

            // 背景滚动（服务端 tick 换算，纯视觉）
            int scroll = (f.tick * 3) % h;
            Bitmap bg = sprites.background();
            dst.set(0, scroll - h, w, scroll);
            canvas.drawBitmap(bg, null, dst, paint);
            dst.set(0, scroll, w, scroll + h);
            canvas.drawBitmap(bg, null, dst, paint);

            drawActors(canvas, f.enemies);
            if (f.boss != null) {
                drawActor(canvas, f.boss);
            }
            drawActors(canvas, f.bullets);
            drawPlayers(canvas, f);

            paintHud(canvas, f, w, h);
            paintStick(canvas);
        } finally {
            canvas.restoreToCount(saved);
        }
    }

    private void drawActors(Canvas canvas, List<BattleFrame.Actor> list) {
        for (BattleFrame.Actor a : list) {
            drawActor(canvas, a);
        }
    }

    private void drawActor(Canvas canvas, BattleFrame.Actor a) {
        if (!a.valid || a.kind == null || a.kind.isEmpty()) {
            return;
        }
        EntityKind kind;
        try {
            kind = EntityKind.valueOf(a.kind);
        } catch (IllegalArgumentException unknown) {
            return;
        }
        Bitmap bitmap = sprites.sprite(kind);
        if (bitmap == null) {
            return;
        }
        dst.set(a.x - a.width / 2f, a.y - a.height / 2f, a.x + a.width / 2f, a.y + a.height / 2f);
        canvas.drawBitmap(bitmap, null, dst, paint);
    }

    private void drawPlayers(Canvas canvas, BattleFrame f) {
        for (BattleFrame.Actor p : f.players) {
            if (!p.valid) {
                continue;
            }
            Bitmap hero = sprites.sprite(EntityKind.HERO_AIRCRAFT);
            dst.set(p.x - p.width / 2f, p.y - p.height / 2f, p.x + p.width / 2f, p.y + p.height / 2f);
            canvas.drawBitmap(hero, null, dst, paint);

            boolean me = myPlayerId != null && myPlayerId.equals(p.playerId);
            textPaint.setTextAlign(Paint.Align.CENTER);
            textPaint.setColor(me ? 0xFF7CFFB2 : 0xFFFFD54F);
            canvas.drawText(me ? "你" : "队友", p.x, p.y - p.height / 2f - 6f, textPaint);
            textPaint.setTextAlign(Paint.Align.LEFT);

            // 血条
            if (p.maxHp > 0 && p.hp >= 0) {
                float bw = 84f;
                barRect.set(p.x - bw / 2f, p.y + p.height / 2f + 4f, p.x + bw / 2f, p.y + p.height / 2f + 12f);
                canvas.drawRect(barRect, barBg);
                float ratio = Math.max(0f, Math.min(1f, p.hp / (float) p.maxHp));
                barRect.right = barRect.left + bw * ratio;
                barFg.setColor(me ? 0xFF3DDC84 : 0xFFFFD54F);
                canvas.drawRect(barRect, barFg);
            }
            if (!p.online) {
                textPaint.setColor(0xFFFF5252);
                canvas.drawText("离线", p.x, p.y - p.height / 2f - 22f, textPaint);
            }
        }
    }

    private void paintHud(Canvas canvas, BattleFrame f, int w, int h) {
        textPaint.setColor(Color.WHITE);
        textPaint.setTextSize(18f);

        // Boss 血条
        if (f.boss != null && f.boss.maxHp > 0 && f.boss.hp >= 0) {
            barRect.set(w * 0.1f, 8f, w * 0.9f, 20f);
            canvas.drawRect(barRect, barBg);
            float ratio = Math.max(0f, Math.min(1f, f.boss.hp / (float) f.boss.maxHp));
            barRect.right = w * 0.1f + (w * 0.8f) * ratio;
            barFg.setColor(0xFFE53935);
            canvas.drawRect(barRect, barFg);
        }

        BattleFrame.Actor mine = null, other = null;
        for (BattleFrame.Actor p : f.players) {
            if (myPlayerId != null && myPlayerId.equals(p.playerId)) {
                mine = p;
            } else {
                other = p;
            }
        }
        int line = 42;
        boolean dashReady = false;
        if (mine != null) {
            canvas.drawText("我  " + mine.score + " 分  HP " + mine.hp + "/" + mine.maxHp, 12f, line, textPaint);
            line += 22;
            dashReady = mine.dashTicks == 0 && mine.invincibleTicks == 0 && mine.cooldownTicks == 0;
            String dashText;
            if (mine.dashTicks > 0) {
                dashText = "冲刺中…";
            } else if (mine.invincibleTicks > 0) {
                dashText = "冲刺无敌 " + mine.invincibleTicks;
            } else if (mine.cooldownTicks > 0) {
                dashText = "冲刺冷却 " + String.format(java.util.Locale.US, "%.1f", mine.cooldownTicks * 0.04f) + " 秒";
            } else {
                dashText = "冲刺就绪";
            }
            canvas.drawText(dashText, 12f, line, textPaint);
            line += 22;
        }
        if (other != null) {
            canvas.drawText("队友 " + other.score + " 分  HP " + other.hp + "/" + other.maxHp, 12f, line, textPaint);
            line += 22;
        }
        canvas.drawText("房间 " + f.roomId + " · 步 " + f.tick, 12f, line, textPaint);

        // 冲刺按钮
        float right = w - DASH_MARGIN;
        float bottom = h - DASH_MARGIN;
        dashButton.set(right - DASH_SIZE, bottom - DASH_SIZE, right, bottom);
        paint.setColor(dashReady ? 0x66FFC107 : 0x33000000);
        canvas.drawRoundRect(dashButton, 18f, 18f, paint);
        textPaint.setTextAlign(Paint.Align.CENTER);
        canvas.drawText("冲刺", dashButton.centerX(), dashButton.centerY() + 7f, textPaint);
        textPaint.setTextAlign(Paint.Align.LEFT);
    }

    private void paintStick(Canvas canvas) {
        if (!stickDown) {
            return;
        }
        FieldTransform t = new FieldTransform(getWidth(), getHeight());
        float bx = t.toLogicX(stickBaseX);
        float by = t.toLogicY(stickBaseY);
        paint.setColor(0x33FFFFFF);
        canvas.drawCircle(bx, by, 46f, paint);
        paint.setColor(0x88FFFFFF);
        float tx = t.toLogicX(stickX);
        float ty = t.toLogicY(stickY);
        canvas.drawCircle(tx, ty, 18f, paint);
    }

    // ---------------------------------------------------------- 触控 → 摇杆/冲刺

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        FieldTransform t = new FieldTransform(getWidth(), getHeight());
        float lx = t.toLogicX(event.getX());
        float ly = t.toLogicY(event.getY());

        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                dashGesture = t.inside(lx, ly) && dashButton.contains(lx, ly);
                if (dashGesture) {
                    controller.dash();
                } else {
                    stickDown = true;
                    stickBaseX = event.getX();
                    stickBaseY = event.getY();
                    stickX = stickBaseX;
                    stickY = stickBaseY;
                    sendStick(0f, 0f, true);
                }
                return true;
            case MotionEvent.ACTION_MOVE:
                if (stickDown) {
                    stickX = event.getX();
                    stickY = event.getY();
                    float dx = stickX - stickBaseX;
                    float dy = stickY - stickBaseY;
                    float len = (float) Math.sqrt(dx * dx + dy * dy);
                    if (len < 10f) {
                        sendStick(0f, 0f, false);
                    } else {
                        float scale = Math.min(1f, len / STICK_RADIUS) / len;
                        sendStick(dx * scale, dy * scale, false);
                    }
                }
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (stickDown) {
                    stickDown = false;
                    sendStick(0f, 0f, true);
                }
                dashGesture = false;
                return true;
            default:
                return super.onTouchEvent(event);
        }
    }

    /** 合并发送：方向不变且距上次不足 80ms 就跳过，避免把服务端 32 条输入队列打满。 */
    private void sendStick(float x, float y, boolean force) {
        long now = System.currentTimeMillis();
        if (!force && Math.abs(x - lastSentX) < 0.03f && Math.abs(y - lastSentY) < 0.03f
                && now - lastSentAt < 80) {
            return;
        }
        lastSentX = x;
        lastSentY = y;
        lastSentAt = now;
        controller.move(x, y);
    }

}

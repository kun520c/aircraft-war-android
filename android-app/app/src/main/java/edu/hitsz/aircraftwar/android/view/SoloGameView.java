package edu.hitsz.aircraftwar.android.view;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.Handler;
import android.os.Looper;
import android.view.MotionEvent;
import android.view.SurfaceHolder;
import android.view.SurfaceView;

import java.util.List;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import edu.hitsz.aircraftwar.android.game.SoloRound;
import edu.hitsz.aircraftwar.android.music.GameAudio;
import edu.hitsz.aircraftwar.android.network.PendingSolo;
import edu.hitsz.aircraftwar.android.render.FieldTransform;
import edu.hitsz.aircraftwar.android.render.SpriteCache;
import edu.hitsz.aircraftwar.core.LogicField;
import edu.hitsz.aircraftwar.core.world.EntityView;
import edu.hitsz.aircraftwar.core.world.HeroStatusView;
import edu.hitsz.aircraftwar.core.world.WorldEvent;
import edu.hitsz.aircraftwar.core.world.WorldView;

/**
 * 单机游戏画面：{@link SurfaceView} + 独立游戏线程 + 固定步长。
 *
 * <p>三个线程边界（课件反复强调的那三条）：
 * <ul>
 *   <li>游戏线程只做「算 + 画」，不碰任何控件、不跳页面；</li>
 *   <li>触控回调在主线程，只把坐标交给 {@link SoloRound}（Core 内部只做数值更新，不加锁也安全）；</li>
 *   <li>终局通过 {@link Handler} 回主线程交给 Activity，保证只跳转一次。</li>
 * </ul>
 *
 * <p>Surface 销毁时必须让线程真正退出，否则退出页面后 Logcat 还在刷绘制日志，
 * 下次进入就会出现双线程、黑屏或闪退。
 */
public final class SoloGameView extends SurfaceView implements SurfaceHolder.Callback, Runnable {

    /** 终局回调，在主线程执行。 */
    public interface Listener {
        void onGameOver(PendingSolo result);
    }

    /** 背景每个逻辑步滚动的像素数。40 ms 一步，3 px/步 ≈ 75 px/s。 */
    private static final int BACKGROUND_SPEED = 3;
    /** 右下角冲刺虚拟按钮的边长（逻辑单位）。 */
    private static final float DASH_SIZE = 92f;
    private static final float DASH_MARGIN = 12f;

    private final SoloRound round;
    private final Listener listener;
    private final GameAudio audio;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private final Paint bitmapPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint hudPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint barBackgroundPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint barForegroundPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dashPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF dst = new RectF();
    private final RectF hudRect = new RectF();
    private final RectF dashButton = new RectF();

    private SpriteCache sprites;
    private Thread loopThread;
    private volatile boolean running;
    private volatile boolean paused;
    private boolean dashGesture;

    /**
     * 触控命令队列。主线程只负责把坐标放进来，游戏线程在每一步之前统一取出执行。
     *
     * <p>不能让触控回调直接调 {@code round.drag()}：那样主线程会和游戏线程同时修改
     * CoreWorld 的内部列表，属于数据竞争，表现为偶发的莫名终局或坐标错乱。
     */
    private final ConcurrentLinkedQueue<float[]> dragQueue = new ConcurrentLinkedQueue<>();
    private final AtomicBoolean dashRequest = new AtomicBoolean(false);

    public SoloGameView(Context context, SoloRound round, GameAudio audio, Listener listener) {
        super(context);
        this.round = round;
        this.audio = audio;
        this.listener = listener;

        hudPaint.setColor(Color.WHITE);
        hudPaint.setTextSize(18f);
        barBackgroundPaint.setColor(0x88000000);
        barForegroundPaint.setColor(0xFFE53935);
        dashPaint.setColor(0x55FFFFFF);

        float right = LogicField.WIDTH - DASH_MARGIN;
        float bottom = LogicField.HEIGHT - DASH_MARGIN;
        dashButton.set(right - DASH_SIZE, bottom - DASH_SIZE, right, bottom);

        getHolder().addCallback(this);
        setFocusable(true);
    }

    // ---------------------------------------------------------------- 生命周期

    @Override
    public void surfaceCreated(SurfaceHolder holder) {
        if (sprites == null) {
            sprites = new SpriteCache(getResources());
        }
        startLoop();
    }

    @Override
    public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {
        // 宽高变化时 FieldTransform 每帧重新计算，这里不需要额外处理
    }

    @Override
    public void surfaceDestroyed(SurfaceHolder holder) {
        stopLoop();
    }

    /** Activity.onResume 调用：恢复推进。 */
    public void onResume() {
        paused = false;
        round.setPaused(false);
        startLoop();
    }

    /** Activity.onPause 调用：冻住 Core 计时，线程仍活着但不再推进。 */
    public void onPause() {
        paused = true;
        round.setPaused(true);
    }

    /** 页面销毁时释放位图。 */
    public void release() {
        stopLoop();
        if (sprites != null) {
            sprites.recycle();
            sprites = null;
        }
    }

    private void startLoop() {
        if (running) {
            return;
        }
        running = true;
        loopThread = new Thread(this, "solo-game-loop");
        loopThread.start();
    }

    private void stopLoop() {
        running = false;
        Thread thread = loopThread;
        loopThread = null;
        if (thread != null) {
            thread.interrupt();
            try {
                thread.join(500);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
        }
    }

    // ---------------------------------------------------------------- 游戏循环

    @Override
    public void run() {
        final long stepNanos = TimeUnit.MILLISECONDS.toNanos(LogicField.STEP_MILLIS);
        long nextStepAt = System.nanoTime();
        try {
            while (running) {
                if (paused) {
                    // 暂停时不推进也不重绘，画面停在上一步
                    nextStepAt = System.nanoTime();
                    TimeUnit.MILLISECONDS.sleep(16);
                    continue;
                }
                applyPendingInput();
                WorldView frame = round.step();
                for (WorldEvent event : frame.getEvents()) {
                    onWorldEvent(event);   // 实验三在这里挂音效，本实验留空
                }
                paintFrame(frame);
                if (frame.isGameOver()) {
                    running = false;
                    final PendingSolo result = round.result();
                    mainHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            listener.onGameOver(result);
                        }
                    });
                    break;
                }
                nextStepAt += stepNanos;
                long now = System.nanoTime();
                if (nextStepAt <= now) {
                    // 落后太多就丢掉积压，不追帧（否则会连跑几十步，越跑越卡）
                    nextStepAt = now + stepNanos;
                }
                TimeUnit.NANOSECONDS.sleep(nextStepAt - now);
            }
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
        }
    }

    /** 一步内发生的领域事件。交给音频层翻译成音乐切换或音效播放。 */
    private void onWorldEvent(WorldEvent event) {
        if (audio != null) {
            audio.onWorldEvent(event);
        }
    }

    /**
     * 在推进下一步之前，把主线程攒下的触控命令一次执行掉。
     * 同一帧里的多次 MOVE 只保留最后一次（中间点没有意义，还多算几次）。
     */
    private void applyPendingInput() {
        float[] latest = null;
        float[] queued;
        while ((queued = dragQueue.poll()) != null) {
            latest = queued;
        }
        if (latest != null) {
            round.drag(latest[0], latest[1], new FieldTransform(getWidth(), getHeight()));
        }
        if (dashRequest.getAndSet(false)) {
            round.dash();
        }
    }

    // ---------------------------------------------------------------- 绘制

    private void paintFrame(WorldView frame) {
        if (sprites == null) {
            return;
        }
        SurfaceHolder holder = getHolder();
        Canvas canvas = null;
        try {
            canvas = holder.lockCanvas();
            if (canvas == null) {
                return;
            }
            paintField(canvas, frame);
        } finally {
            if (canvas != null) {
                // 必须成对调用，否则下一帧会一直阻塞在 lockCanvas
                holder.unlockCanvasAndPost(canvas);
            }
        }
    }

    private void paintField(Canvas canvas, WorldView frame) {
        int width = LogicField.WIDTH;
        int height = LogicField.HEIGHT;
        FieldTransform transform = new FieldTransform(canvas.getWidth(), canvas.getHeight());

        canvas.drawColor(Color.BLACK);
        int saved = canvas.save();
        try {
            canvas.translate(transform.left(), transform.top());
            canvas.scale(transform.scale(), transform.scale());
            canvas.clipRect(0, 0, width, height);

            // 背景双图首尾相接，按 tick 滚动
            int scroll = (frame.getTick() * BACKGROUND_SPEED) % height;
            Bitmap background = sprites.background();
            dst.set(0, scroll - height, width, scroll);
            canvas.drawBitmap(background, null, dst, bitmapPaint);
            dst.set(0, scroll, width, scroll + height);
            canvas.drawBitmap(background, null, dst, bitmapPaint);

            // 绘制顺序：道具 → 敌机 → 敌弹 → 我方子弹 → 英雄
            drawAll(canvas, frame.getProps());
            drawAll(canvas, frame.getEnemies());
            drawAll(canvas, frame.getEnemyBullets());
            drawAll(canvas, frame.getHeroBullets());
            drawSprite(canvas, frame.getHero());

            paintHud(canvas, frame);
            paintDashButton(canvas, frame);
            if (frame.isGameOver()) {
                paintGameOver(canvas, frame);
            }
        } finally {
            canvas.restoreToCount(saved);
        }
    }

    private void drawAll(Canvas canvas, List<EntityView> entities) {
        for (EntityView entity : entities) {
            drawSprite(canvas, entity);
        }
    }

    private void drawSprite(Canvas canvas, EntityView entity) {
        if (entity == null || !entity.isValid()) {
            return;
        }
        Bitmap bitmap = sprites.sprite(entity.getKind());
        if (bitmap == null) {
            return;
        }
        // 快照给的是中心坐标，绘制要的是左上角
        float left = entity.getLocationX() - entity.getWidth() / 2f;
        float top = entity.getLocationY() - entity.getHeight() / 2f;
        dst.set(left, top, left + entity.getWidth(), top + entity.getHeight());
        canvas.drawBitmap(bitmap, null, dst, bitmapPaint);
    }

    private void paintHud(Canvas canvas, WorldView frame) {
        int width = LogicField.WIDTH;

        // Boss 血条：单机活 Boss 已经画在 enemies 里，这里只补一条血条
        EntityView boss = frame.getBoss();
        if (boss != null && boss.getHp() != null && boss.getMaxHp() != null && boss.getMaxHp() > 0) {
            float left = width * 0.1f;
            float right = width * 0.9f;
            hudRect.set(left, 8f, right, 20f);
            canvas.drawRect(hudRect, barBackgroundPaint);
            float ratio = Math.max(0f, Math.min(1f, boss.getHp() / (float) boss.getMaxHp()));
            hudRect.right = left + (right - left) * ratio;
            canvas.drawRect(hudRect, barForegroundPaint);
        }

        canvas.drawText("分数 " + frame.getScore(), 12f, 42f, hudPaint);

        EntityView hero = frame.getHero();
        if (hero.getHp() != null) {
            canvas.drawText("HP " + hero.getHp() + "/" + hero.getMaxHp(), 12f, 66f, hudPaint);
        }

        HeroStatusView status = frame.getHeroStatus();
        if (status != null) {
            canvas.drawText("Lv." + status.getLevel() + "  " + status.getExperience()
                    + "/" + status.getExperienceToNextLevel(), 12f, 90f, hudPaint);
            String dashText = status.getCooldownTicks() > 0
                    ? "冲刺冷却 " + status.getCooldownTicks()
                    : "冲刺就绪";
            canvas.drawText(dashText, 12f, 114f, hudPaint);
        }
    }

    private void paintDashButton(Canvas canvas, WorldView frame) {
        HeroStatusView status = frame.getHeroStatus();
        boolean ready = status == null || status.getCooldownTicks() == 0;
        dashPaint.setColor(ready ? 0x66FFC107 : 0x33000000);
        canvas.drawRoundRect(dashButton, 18f, 18f, dashPaint);

        String text = ready ? "冲刺" : "冷却";
        hudPaint.setTextAlign(Paint.Align.CENTER);
        canvas.drawText(text, dashButton.centerX(), dashButton.centerY() + 7f, hudPaint);
        hudPaint.setTextAlign(Paint.Align.LEFT);
    }

    private void paintGameOver(Canvas canvas, WorldView frame) {
        hudRect.set(0f, LogicField.HEIGHT / 2f - 70f,
                LogicField.WIDTH, LogicField.HEIGHT / 2f + 70f);
        canvas.drawRect(hudRect, barBackgroundPaint);
        hudPaint.setTextAlign(Paint.Align.CENTER);
        hudPaint.setTextSize(30f);
        canvas.drawText("游戏结束", LogicField.WIDTH / 2f,
                LogicField.HEIGHT / 2f - 8f, hudPaint);
        hudPaint.setTextSize(22f);
        canvas.drawText("得分 " + frame.getScore(), LogicField.WIDTH / 2f,
                LogicField.HEIGHT / 2f + 34f, hudPaint);
        hudPaint.setTextSize(18f);
        hudPaint.setTextAlign(Paint.Align.LEFT);
    }

    // ---------------------------------------------------------------- 触控

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        int viewWidth = getWidth();
        int viewHeight = getHeight();
        FieldTransform transform = new FieldTransform(viewWidth, viewHeight);

        float viewX = event.getX();
        float viewY = event.getY();

        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                float logicX = transform.toLogicX(viewX);
                float logicY = transform.toLogicY(viewY);
                dashGesture = transform.inside(logicX, logicY) && dashButton.contains(logicX, logicY);
                if (dashGesture) {
                    dashRequest.set(true);
                } else {
                    dragQueue.offer(new float[]{viewX, viewY});
                }
                return true;
            case MotionEvent.ACTION_MOVE:
                if (!dashGesture) {
                    dragQueue.offer(new float[]{viewX, viewY});
                }
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                dashGesture = false;
                return true;
            default:
                return super.onTouchEvent(event);
        }
    }
}

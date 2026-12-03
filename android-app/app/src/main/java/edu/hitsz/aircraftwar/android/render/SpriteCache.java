package edu.hitsz.aircraftwar.android.render;

import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

import java.util.EnumMap;
import java.util.Map;

import edu.hitsz.aircraftwar.android.R;
import edu.hitsz.aircraftwar.core.entity.EntityKind;

/**
 * 13 类实体 + 背景的位图缓存。
 *
 * <p>课件强调的两个点都在这里：
 * <ul>
 *   <li>图片只解码一次，循环里只做 {@code Canvas.drawBitmap}，绝不每帧 decode；</li>
 *   <li>{@code inScaled = false}。素材放在 {@code res/drawable} 会按屏幕密度放大
 *       （xxhdpi 上直接 ×3），解出来的图会比 {@link EntityKind} 里的逻辑尺寸大一圈，
 *       画出来和碰撞框就对不上。</li>
 * </ul>
 */
public final class SpriteCache {
    private final Map<EntityKind, Bitmap> sprites = new EnumMap<>(EntityKind.class);
    private final Bitmap background;

    public SpriteCache(Resources resources) {
        sprites.put(EntityKind.HERO_AIRCRAFT, decode(resources, R.drawable.hero));
        sprites.put(EntityKind.MOB_ENEMY, decode(resources, R.drawable.mob));
        sprites.put(EntityKind.ELITE_ENEMY, decode(resources, R.drawable.elite));
        sprites.put(EntityKind.ELITE_ENEMY_PLUS, decode(resources, R.drawable.elite_plus));
        sprites.put(EntityKind.SUPER_ELITE_ENEMY, decode(resources, R.drawable.elite_pro));
        sprites.put(EntityKind.BOSS_ENEMY, decode(resources, R.drawable.boss));
        sprites.put(EntityKind.HERO_BULLET, decode(resources, R.drawable.bullet_hero));
        sprites.put(EntityKind.ENEMY_BULLET, decode(resources, R.drawable.bullet_enemy));
        sprites.put(EntityKind.BLOOD_SUPPLY, decode(resources, R.drawable.prop_blood));
        sprites.put(EntityKind.FIRE_SUPPLY, decode(resources, R.drawable.prop_bullet));
        sprites.put(EntityKind.SUPER_FIRE_SUPPLY, decode(resources, R.drawable.prop_bullet_plus));
        sprites.put(EntityKind.BOMB_SUPPLY, decode(resources, R.drawable.prop_bomb));
        sprites.put(EntityKind.FROZEN_SUPPLY, decode(resources, R.drawable.prop_freeze));
        background = decode(resources, R.drawable.bg);
    }

    private static Bitmap decode(Resources resources, int id) {
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inScaled = false;
        return BitmapFactory.decodeResource(resources, id, options);
    }

    /** 取某一类实体的位图；缺图时返回 {@code null}，调用方需跳过绘制。 */
    public Bitmap sprite(EntityKind kind) {
        return sprites.get(kind);
    }

    public Bitmap background() {
        return background;
    }

    /** 页面彻底结束时释放，避免大图长期占内存。 */
    public void recycle() {
        for (Bitmap bitmap : sprites.values()) {
            if (bitmap != null) {
                bitmap.recycle();
            }
        }
        sprites.clear();
        if (background != null) {
            background.recycle();
        }
    }
}

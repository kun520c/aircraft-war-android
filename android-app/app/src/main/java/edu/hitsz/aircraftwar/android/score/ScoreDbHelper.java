package edu.hitsz.aircraftwar.android.score;

import android.content.Context;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

/**
 * 数据库创建与版本升级。
 *
 * <p>课件要求的两个回调：
 * <ul>
 *   <li>{@link #onCreate}：数据库文件第一次创建时调用，执行建表 SQL；</li>
 *   <li>{@link #onUpgrade}：版本号升高时调用，处理表结构迁移。</li>
 * </ul>
 *
 * <p>数据库文件自动落在应用沙箱：{@code /data/data/edu.hitsz.aircraftwar.android/databases/}，
 * 不要硬编码路径 —— 用 {@link android.content.Context#getDatabasePath(String)} 或
 * Android Studio 的 Device Explorer 查看即可。
 */
public final class ScoreDbHelper extends SQLiteOpenHelper {

    public static final String DB_NAME = "aircraftwar.db";
    /** 改动表结构时把这个数字 +1，系统就会回调 onUpgrade。 */
    public static final int DB_VERSION = 1;

    public static final String TABLE = "score";
    public static final String COL_ID = "_id";
    public static final String COL_MATCH_ID = "client_match_id";
    public static final String COL_NAME = "display_name";
    public static final String COL_DIFFICULTY = "difficulty";
    public static final String COL_SCORE = "score";
    public static final String COL_FINISHED_AT = "finished_at_ms";
    public static final String COL_OWNER = "owner";
    public static final String COL_SERVER_ID = "server_record_id";

    private static final String SQL_CREATE =
            "CREATE TABLE IF NOT EXISTS " + TABLE + " ("
                    + COL_ID + " INTEGER PRIMARY KEY AUTOINCREMENT, "
                    + COL_MATCH_ID + " TEXT NOT NULL UNIQUE, "
                    + COL_NAME + " TEXT NOT NULL, "
                    + COL_DIFFICULTY + " TEXT NOT NULL, "
                    + COL_SCORE + " INTEGER NOT NULL, "
                    + COL_FINISHED_AT + " INTEGER NOT NULL, "
                    + COL_OWNER + " TEXT, "
                    + COL_SERVER_ID + " INTEGER)";

    /** 排行榜查询用：分数降序，同分时先完成的排前面。 */
    private static final String SQL_CREATE_INDEX =
            "CREATE INDEX IF NOT EXISTS idx_score_rank ON " + TABLE + " ("
                    + COL_SCORE + " DESC, " + COL_FINISHED_AT + " ASC)";

    public ScoreDbHelper(Context context) {
        super(context, DB_NAME, null, DB_VERSION);
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL(SQL_CREATE);
        db.execSQL(SQL_CREATE_INDEX);
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        // 课程阶段用最直白的做法：升级即重建。真实产品必须写迁移脚本（ALTER TABLE / 数据搬迁），
        // 否则用户升级 App 会丢成绩 —— 这一点现场讲解时要说出来。
        db.execSQL("DROP TABLE IF EXISTS " + TABLE);
        onCreate(db);
    }
}

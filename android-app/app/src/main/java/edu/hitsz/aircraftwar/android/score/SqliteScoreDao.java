package edu.hitsz.aircraftwar.android.score;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import java.util.ArrayList;
import java.util.List;

/**
 * {@link ScoreDao} 的 SQLite 实现。
 *
 * <p>这一层只做三件事：拼 SQL、执行、把 Cursor 翻译成对象。
 * 所有数据库读写都是阻塞调用，调用方负责放进工作线程（见 RankingActivity）。
 *
 * <p>注意课件强调的两个细节：
 * <ul>
 *   <li>{@code delete} 的 where 用 {@code ?} 占位符传参，不做字符串拼接，避免 SQL 注入；</li>
 *   <li>每个 Cursor 用完必须 {@code close()}，否则游标泄漏，数据量大了会崩。</li>
 * </ul>
 */
public final class SqliteScoreDao implements ScoreDao {

    private static final String[] COLUMNS = {
            ScoreDbHelper.COL_ID,
            ScoreDbHelper.COL_MATCH_ID,
            ScoreDbHelper.COL_NAME,
            ScoreDbHelper.COL_DIFFICULTY,
            ScoreDbHelper.COL_SCORE,
            ScoreDbHelper.COL_FINISHED_AT,
            ScoreDbHelper.COL_OWNER,
            ScoreDbHelper.COL_SERVER_ID
    };

    private final ScoreDbHelper helper;

    public SqliteScoreDao(Context context) {
        this.helper = new ScoreDbHelper(context.getApplicationContext());
    }

    @Override
    public long insert(ScoreRecord record) {
        SQLiteDatabase db = helper.getWritableDatabase();
        ContentValues values = new ContentValues();
        values.put(ScoreDbHelper.COL_MATCH_ID, record.clientMatchId);
        values.put(ScoreDbHelper.COL_NAME, record.displayName);
        values.put(ScoreDbHelper.COL_DIFFICULTY, record.difficulty);
        values.put(ScoreDbHelper.COL_SCORE, record.score);
        values.put(ScoreDbHelper.COL_FINISHED_AT, record.finishedAtMs);
        if (record.owner != null) {
            values.put(ScoreDbHelper.COL_OWNER, record.owner);
        }
        if (record.serverRecordId != null) {
            values.put(ScoreDbHelper.COL_SERVER_ID, record.serverRecordId);
        }

        // client_match_id 上有唯一约束：同一局重复保存会忽略，返回 -1，
        // 这样"终局只计一次"由数据库约束保证，而不是靠界面上判断。
        return db.insertWithOnConflict(ScoreDbHelper.TABLE, null, values, SQLiteDatabase.CONFLICT_IGNORE);
    }

    @Override
    public List<ScoreRecord> queryRanking() {
        return queryRanking(null);
    }

    @Override
    public List<ScoreRecord> queryRanking(String difficulty) {
        SQLiteDatabase db = helper.getReadableDatabase();

        String selection = null;
        String[] args = null;
        if (difficulty != null) {
            selection = ScoreDbHelper.COL_DIFFICULTY + "=?";
            args = new String[]{difficulty};
        }

        // 排行榜顺序：分数降序 → 完成时间升序 → 主键升序（保证同分同时间时顺序稳定）
        String orderBy = ScoreDbHelper.COL_SCORE + " DESC, "
                + ScoreDbHelper.COL_FINISHED_AT + " ASC, "
                + ScoreDbHelper.COL_ID + " ASC";

        List<ScoreRecord> result = new ArrayList<>();
        Cursor cursor = null;
        try {
            cursor = db.query(ScoreDbHelper.TABLE, COLUMNS, selection, args, null, null, orderBy);
            while (cursor.moveToNext()) {
                result.add(read(cursor));
            }
        } finally {
            if (cursor != null) {
                cursor.close();
            }
        }
        return result;
    }

    @Override
    public boolean deleteById(long id) {
        SQLiteDatabase db = helper.getWritableDatabase();
        int rows = db.delete(ScoreDbHelper.TABLE, ScoreDbHelper.COL_ID + "=?", new String[]{String.valueOf(id)});
        return rows > 0;
    }

    @Override
    public int count() {
        SQLiteDatabase db = helper.getReadableDatabase();
        Cursor cursor = null;
        try {
            cursor = db.rawQuery("SELECT COUNT(*) FROM " + ScoreDbHelper.TABLE, null);
            return cursor.moveToFirst() ? cursor.getInt(0) : 0;
        } finally {
            if (cursor != null) {
                cursor.close();
            }
        }
    }

    @Override
    public List<ScoreRecord> queryUnsynced() {
        SQLiteDatabase db = helper.getReadableDatabase();
        List<ScoreRecord> result = new ArrayList<>();
        Cursor cursor = null;
        try {
            cursor = db.query(ScoreDbHelper.TABLE, COLUMNS,
                    ScoreDbHelper.COL_SERVER_ID + " IS NULL", null, null, null,
                    ScoreDbHelper.COL_FINISHED_AT + " ASC");
            while (cursor.moveToNext()) {
                result.add(read(cursor));
            }
        } finally {
            if (cursor != null) {
                cursor.close();
            }
        }
        return result;
    }

    @Override
    public boolean updateOwner(String clientMatchId, String owner) {
        SQLiteDatabase db = helper.getWritableDatabase();
        ContentValues values = new ContentValues();
        values.put(ScoreDbHelper.COL_OWNER, owner);
        return db.update(ScoreDbHelper.TABLE, values, ScoreDbHelper.COL_MATCH_ID + "=?",
                new String[]{clientMatchId}) > 0;
    }

    @Override
    public boolean markUploaded(String clientMatchId, long serverRecordId) {
        SQLiteDatabase db = helper.getWritableDatabase();
        ContentValues values = new ContentValues();
        values.put(ScoreDbHelper.COL_SERVER_ID, serverRecordId);
        return db.update(ScoreDbHelper.TABLE, values, ScoreDbHelper.COL_MATCH_ID + "=?",
                new String[]{clientMatchId}) > 0;
    }

    @Override
    public int renameAll(String displayName) {
        SQLiteDatabase db = helper.getWritableDatabase();
        ContentValues values = new ContentValues();
        values.put(ScoreDbHelper.COL_NAME, displayName);
        return db.update(ScoreDbHelper.TABLE, values,
                ScoreDbHelper.COL_NAME + "<>?", new String[]{displayName});
    }

    /** Cursor → 对象。列索引从 0 按 {@link #COLUMNS} 的顺序取值。 */
    private static ScoreRecord read(Cursor cursor) {
        return new ScoreRecord(
                cursor.getLong(0),
                cursor.getString(1),
                cursor.getString(2),
                cursor.getString(3),
                cursor.getInt(4),
                cursor.getLong(5),
                cursor.isNull(6) ? null : cursor.getString(6),
                cursor.isNull(7) ? null : cursor.getLong(7));
    }
}

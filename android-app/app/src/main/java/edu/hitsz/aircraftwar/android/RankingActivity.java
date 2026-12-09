package edu.hitsz.aircraftwar.android;

import android.app.Activity;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.ListView;
import android.widget.TextView;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import edu.hitsz.aircraftwar.android.score.ScoreAdapter;
import edu.hitsz.aircraftwar.android.score.ScoreRecord;
import edu.hitsz.aircraftwar.android.score.SqliteScoreDao;

/**
 * 本地排行榜页（实验四）。
 *
 * <p>三层职责分明，现场讲解可以照这条线走：
 * <pre>
 *   Activity（这个类）  —— 只管界面与线程调度
 *        ↓ 只依赖接口
 *   ScoreDao（接口）    —— 定义"能做什么"
 *        ↓ 实现
 *   SqliteScoreDao      —— 拼 SQL、读写 Cursor
 *        ↓
 *   ScoreDbHelper       —— 建表 / 升级
 * </pre>
 *
 * <p>线程约定：数据库读写**全部**放进 {@link #dbExecutor} 这个单线程池，
 * 查完再用 {@code runOnUiThread} 回到主线程改 Adapter。
 * 这样既不会在主线程碰磁盘（避免 ANR），也不会出现两个线程同时改同一个表。
 */
public final class RankingActivity extends Activity implements ScoreAdapter.OnDeleteListener {

    private final ExecutorService dbExecutor = Executors.newSingleThreadExecutor();

    private SqliteScoreDao scoreDao;
    private ScoreAdapter adapter;
    private ListView listView;
    private TextView emptyView;
    private TextView summaryView;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_ranking);

        scoreDao = new SqliteScoreDao(this);
        adapter = new ScoreAdapter(this, this);

        listView = findViewById(R.id.lv_rank);
        listView.setAdapter(adapter);
        emptyView = findViewById(R.id.tv_empty);
        summaryView = findViewById(R.id.tv_summary);

        Button back = findViewById(R.id.btn_back);
        back.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        reload();
    }

    @Override
    protected void onDestroy() {
        dbExecutor.shutdown();
        super.onDestroy();
    }

    /** 查询全量并刷新列表。 */
    private void reload() {
        dbExecutor.execute(new Runnable() {
            @Override
            public void run() {
                final List<ScoreRecord> records = scoreDao.queryRanking();
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        adapter.setItems(records);
                        adapter.notifyDataSetChanged();
                        renderState(records.size());
                    }
                });
            }
        });
    }

    @Override
    public void onDelete(final ScoreRecord record) {
        dbExecutor.execute(new Runnable() {
            @Override
            public void run() {
                final boolean removed = scoreDao.deleteById(record.id);
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (!removed) {
                            return;
                        }
                        // 先删数据源再刷新，名次会跟着重排
                        adapter.remove(record);
                        adapter.notifyDataSetChanged();
                        renderState(adapter.getCount());
                    }
                });
            }
        });
    }

    /** 列表为空时显示提示文案；有数据时显示总场次。 */
    private void renderState(int size) {
        boolean empty = size == 0;
        emptyView.setVisibility(empty ? View.VISIBLE : View.GONE);
        listView.setVisibility(empty ? View.GONE : View.VISIBLE);
        summaryView.setText(empty ? "" : "共 " + size + " 局记录");
    }
}

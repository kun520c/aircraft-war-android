package edu.hitsz.aircraftwar.android.score;

import android.content.Context;
import android.graphics.Color;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

import edu.hitsz.aircraftwar.android.R;

/**
 * 排行榜列表适配器（实验四要求的「自定义 Adapter + ViewHolder」）。
 *
 * <p>三个要点：
 * <ol>
 *   <li><b>getView 复用 convertView</b>：滑动时不重复 inflate 布局；</li>
 *   <li><b>ViewHolder 缓存子控件</b>：避免每行都 findViewById；</li>
 *   <li><b>数据变化后 notifyDataSetChanged</b>：由调用方在改完 {@link #setItems} 后触发。</li>
 * </ol>
 */
public final class ScoreAdapter extends BaseAdapter {

    /** 行内删除按钮的回调，交回给 Activity 处理（Adapter 不碰数据库）。 */
    public interface OnDeleteListener {
        void onDelete(ScoreRecord record);
    }

    private final Context context;
    private final OnDeleteListener deleteListener;
    private final List<ScoreRecord> items = new ArrayList<>();
    private final SimpleDateFormat timeFormat = new SimpleDateFormat("MM-dd HH:mm", Locale.getDefault());

    public ScoreAdapter(Context context, OnDeleteListener deleteListener) {
        this.context = context;
        this.deleteListener = deleteListener;
    }

    /** 整份替换数据源；调用后需要自己调 {@link #notifyDataSetChanged()}。 */
    public void setItems(List<ScoreRecord> records) {
        items.clear();
        if (records != null) {
            items.addAll(records);
        }
    }

    /** 移除一条（删除成功后立即刷新，不必重新查库）。 */
    public void remove(ScoreRecord record) {
        for (int i = 0; i < items.size(); i++) {
            if (items.get(i).id == record.id) {
                items.remove(i);
                return;
            }
        }
    }

    @Override
    public int getCount() {
        return items.size();
    }

    @Override
    public ScoreRecord getItem(int position) {
        return items.get(position);
    }

    @Override
    public long getItemId(int position) {
        return items.get(position).id;
    }

    @Override
    public View getView(int position, View convertView, ViewGroup parent) {
        ViewHolder holder;
        if (convertView == null) {
            convertView = LayoutInflater.from(context).inflate(R.layout.item_score, parent, false);
            holder = new ViewHolder();
            holder.rank = convertView.findViewById(R.id.tv_rank);
            holder.name = convertView.findViewById(R.id.tv_name);
            holder.detail = convertView.findViewById(R.id.tv_detail);
            holder.score = convertView.findViewById(R.id.tv_score);
            holder.delete = convertView.findViewById(R.id.btn_delete);
            convertView.setTag(holder);
        } else {
            holder = (ViewHolder) convertView.getTag();
        }

        final ScoreRecord record = items.get(position);

        holder.rank.setText(String.valueOf(position + 1));
        holder.name.setText(TextUtils.isEmpty(record.displayName) ? "玩家" : record.displayName);
        holder.detail.setText(difficultyLabel(record.difficulty)
                + " · " + timeFormat.format(new Date(record.finishedAtMs)));
        holder.score.setText(String.valueOf(record.score));

        // 第一名高亮：名次金色加粗，整行背景稍亮
        boolean champion = position == 0;
        holder.rank.setTextColor(champion ? 0xFFFFD54F : Color.GRAY);
        holder.name.setTextColor(champion ? 0xFFFFD54F : Color.WHITE);
        holder.name.setTypeface(null, champion ? android.graphics.Typeface.BOLD : android.graphics.Typeface.NORMAL);
        convertView.setBackgroundColor(champion ? 0x22FFD54F : Color.TRANSPARENT);

        holder.delete.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                deleteListener.onDelete(record);
            }
        });

        return convertView;
    }

    private static String difficultyLabel(String difficulty) {
        if ("EASY".equals(difficulty)) {
            return "简单";
        }
        if ("HARD".equals(difficulty)) {
            return "困难";
        }
        return "普通";
    }

    /** 缓存行内控件引用，配合 convertView 复用。 */
    private static final class ViewHolder {
        TextView rank;
        TextView name;
        TextView detail;
        TextView score;
        Button delete;
    }
}

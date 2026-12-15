package edu.hitsz.aircraftwar.android.online;

import android.content.Context;
import android.graphics.Color;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

import edu.hitsz.aircraftwar.android.R;

/**
 * 在线排行榜 / 个人历史的适配器。
 *
 * <p>数据来自 HTTP v2：{@code /api/v2/leaderboards}（公开榜，可匿名）
 * 和 {@code /api/v2/me/matches}（本人历史，需要游客凭据）。
 * 每条记录字段相同：nickname / mode / difficulty / score / finishedAtMs … 见协议文档。
 */
public final class OnlineScoreAdapter extends BaseAdapter {

    private final Context context;
    private final List<JSONObject> items = new ArrayList<>();
    private final SimpleDateFormat timeFormat = new SimpleDateFormat("MM-dd HH:mm", Locale.getDefault());

    public OnlineScoreAdapter(Context context) {
        this.context = context;
    }

    public void setItems(JSONArray array) {
        items.clear();
        if (array != null) {
            for (int i = 0; i < array.length(); i++) {
                JSONObject o = array.optJSONObject(i);
                if (o != null) {
                    items.add(o);
                }
            }
        }
    }

    @Override
    public int getCount() {
        return items.size();
    }

    @Override
    public JSONObject getItem(int position) {
        return items.get(position);
    }

    @Override
    public long getItemId(int position) {
        return position;
    }

    @Override
    public View getView(int position, View convertView, ViewGroup parent) {
        ViewHolder holder;
        if (convertView == null) {
            convertView = LayoutInflater.from(context).inflate(R.layout.item_online_score, parent, false);
            holder = new ViewHolder();
            holder.rank = convertView.findViewById(R.id.tv_online_rank);
            holder.name = convertView.findViewById(R.id.tv_online_name);
            holder.detail = convertView.findViewById(R.id.tv_online_detail);
            holder.score = convertView.findViewById(R.id.tv_online_score);
            convertView.setTag(holder);
        } else {
            holder = (ViewHolder) convertView.getTag();
        }
        JSONObject o = items.get(position);
        holder.rank.setText(String.valueOf(position + 1));
        holder.name.setText(o.optString("nickname", "匿名"));
        String detail = modeLabel(o.optString("mode")) + " · " + difficultyLabel(o.optString("difficulty"))
                + " · " + timeFormat.format(new Date(o.optLong("finishedAtMs", 0)));
        String outcome = o.isNull("outcome") ? null : o.optString("outcome", null);
        if (outcome != null && !outcome.isEmpty()) {
            detail += " · " + outcomeLabel(outcome);
        }
        if (!o.optBoolean("leaderboardEligible", true)) {
            detail += " · 不入榜";
        }
        holder.detail.setText(detail);
        holder.score.setText(String.valueOf(o.optInt("score", 0)));
        boolean top = position == 0;
        holder.rank.setTextColor(top ? 0xFFFFD54F : Color.GRAY);
        holder.name.setTextColor(top ? 0xFFFFD54F : Color.WHITE);
        return convertView;
    }

    private static String modeLabel(String mode) {
        return "COOP".equals(mode) ? "双人协作" : "单机";
    }

    private static String difficultyLabel(String d) {
        if ("EASY".equals(d)) {
            return "简单";
        }
        if ("HARD".equals(d)) {
            return "困难";
        }
        return "普通";
    }

    private static String outcomeLabel(String outcome) {
        switch (outcome) {
            case "VICTORY":
                return "胜利";
            case "DEFEAT":
                return "失败";
            case "COMPLETED":
                return "完成";
            case "ABORTED":
                return "中止";
            default:
                return outcome;
        }
    }

    private static final class ViewHolder {
        TextView rank;
        TextView name;
        TextView detail;
        TextView score;
    }
}

package edu.hitsz.aircraftwar.android.score;

import java.util.List;

/**
 * 成绩存储的统一接口 —— 实验四的核心设计点。
 *
 * <p>课件强调「沿用 Windows DAO 模式，同一套 DAO 接口只需替换实现类」：
 * 桌面版有 {@code ScoreDaoImpl}（写文件），Android 版有 {@link SqliteScoreDao}（写数据库）。
 * Activity 与 Adapter 只依赖这个接口，所以换存储方式不动界面代码。
 *
 * <p>方法刻意保持同步阻塞：调用方负责放到工作线程，DAO 自己不创建线程，
 * 这样它既能在 Activity 里用，也能在测试里直接调。
 */
public interface ScoreDao {

    /**
     * 插入一条成绩。
     *
     * @return 新行的 _id；若 {@code clientMatchId} 已存在（重复提交）则返回 -1。
     */
    long insert(ScoreRecord record);

    /** 按分数降序、同分按完成时间升序返回全部记录（排行榜顺序）。 */
    List<ScoreRecord> queryRanking();

    /** 按难度过滤的排行榜；{@code difficulty} 为 null 表示不过滤。 */
    List<ScoreRecord> queryRanking(String difficulty);

    /** 按数据库主键删除一条记录，返回是否真的删掉了。 */
    boolean deleteById(long id);

    /** 记录总数，用于界面显示"共 N 局"。 */
    int count();

    /** 尚未上传到服务端的本地成绩（server_record_id 为空），按完成时间排序。实验五补传用。 */
    List<ScoreRecord> queryUnsynced();

    /** 把一条本地成绩绑定到游客 playerId（补传前先落库，失败重试时仍复用同一归属）。 */
    boolean updateOwner(String clientMatchId, String owner);

    /** 上传成功后回写服务端记录 id，之后不再重复上传。 */
    boolean markUploaded(String clientMatchId, long serverRecordId);

    /** 名称系统：把本地所有历史成绩的显示名改成新昵称，返回被改动的行数。 */
    int renameAll(String displayName);
}

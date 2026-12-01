package edu.hitsz.aircraftwar.android.network;

import android.content.Context;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/** 仅暂存待上传成绩。保存、绑定、上传和移除由客户端的同一后台队列串行调用。 */
public final class PendingSoloStore {
    private static final Pattern MATCH_ID = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._-]{0,63}");
    private static final String SUFFIX = ".solo";
    private final Path directory;

    public PendingSoloStore(Context context) throws IOException {
        directory = context.getNoBackupFilesDir().toPath().resolve("aircraft-pending-solo");
        Files.createDirectories(directory);
    }

    /** 写入完整记录后再替换旧版本。绑定前后的记录使用同一文件。 */
    public void save(PendingSolo row) throws IOException {
        Path target = path(row.matchId);
        Path temp = Files.createTempFile(directory, "pending-", ".tmp");
        try {
            try (var file = new FileOutputStream(temp.toFile());
                    var out = new DataOutputStream(file)) {
                out.writeUTF(row.difficulty);
                out.writeInt(row.score);
                out.writeLong(row.finishedAtMs);
                out.writeUTF(row.owner == null ? "" : row.owner);
                out.flush();
                file.getFD().sync();
            }
            Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    public List<PendingSolo> list() throws IOException {
        List<PendingSolo> rows = new ArrayList<>();
        try (var files = Files.newDirectoryStream(directory, "*" + SUFFIX)) {
            for (Path file : files) {
                String name = file.getFileName().toString();
                String matchId = name.substring(0, name.length() - SUFFIX.length());
                try (var in = new DataInputStream(Files.newInputStream(file))) {
                    String difficulty = in.readUTF();
                    int score = in.readInt();
                    long finishedAtMs = in.readLong();
                    String owner = in.readUTF();
                    rows.add(new PendingSolo(matchId, difficulty, score, finishedAtMs,
                            owner.isEmpty() ? null : owner));
                }
            }
        }
        return rows;
    }

    /** 收到成功回执后移除，超时或写失败时保留原记录。 */
    public void remove(String matchId) throws IOException {
        Files.deleteIfExists(path(matchId));
    }

    private Path path(String matchId) {
        if (matchId == null || !MATCH_ID.matcher(matchId).matches()) {
            throw new IllegalArgumentException("本地对局键无效");
        }
        return directory.resolve(matchId + SUFFIX);
    }
}

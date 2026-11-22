package edu.hitsz.aircraftwar.server.battle;

import edu.hitsz.aircraftwar.server.auth.AuthFailure;
import edu.hitsz.aircraftwar.server.auth.AuthModels.AuthenticatedPlayer;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Set;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.WebSocketSession;

@Component
public class RoomManager {
    public static final long RECONNECT_GRACE_MS = 30_000;
    public static final int HEARTBEAT_TIMEOUT_MS = 30_000;
    static final int RESULT_CAPACITY = 512;
    private final Map<UUID, RetainedResult> retainedResults = new LinkedHashMap<>();
    private final Map<String, GameRoom> rooms = new HashMap<>();
    private final Map<UUID, String> playerRooms = new HashMap<>();
    private final SecureRandom random = new SecureRandom();
    private final Clock clock;

    // Match publication, transitions and the single-consumer result queue share this monitor.
    static final int MATCH_EVENT_CAPACITY = 256;
    private final ArrayDeque<MatchEvent> matchEvents = new ArrayDeque<>(MATCH_EVENT_CAPACITY);
    // Survives room removal, but never follows a player to a newer Binding or room.
    private final Map<String, MatchDelivery> deliveries = new HashMap<>();
    private int reservedEnds;
    private boolean acceptingMatches = true;

    private final ConnectionRegistry connections;
    private final ApplicationEventPublisher lobbyEvents;

    public RoomManager(Clock clock, ConnectionRegistry connections, ApplicationEventPublisher lobbyEvents) {
        this.clock = clock;
        this.connections = connections;
        this.lobbyEvents = lobbyEvents;
    }

    public synchronized Update create(AuthenticatedPlayer player, String difficulty) {
        if (!List.of("EASY", "MEDIUM", "HARD").contains(difficulty)) {
            throw error("INVALID_INPUT", "难度必须是 EASY、MEDIUM 或 HARD");
        }
        requireOutside(player.playerId());
        retainedResults.remove(player.playerId());
        String roomId;
        do {
            byte[] bytes = new byte[9];
            random.nextBytes(bytes);
            roomId = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        } while (rooms.containsKey(roomId));
        GameRoom room = new GameRoom(this, roomId, player.playerId(), difficulty);
        room.members.put(player.playerId(), new GameRoom.Member(player));
        rooms.put(roomId, room);
        playerRooms.put(player.playerId(), roomId);
        return snapshot(room, recipients(room));
    }

    public synchronized Update join(AuthenticatedPlayer player, String roomId) {
        requireOutside(player.playerId());
        GameRoom room = requireRoom(roomId);
        requireWaiting(room);
        if (room.members.size() >= 2) {
            throw error("ROOM_FULL", "房间已满，断线保留成员仍占据位置");
        }
        retainedResults.remove(player.playerId());
        room.members.put(player.playerId(), new GameRoom.Member(player));
        playerRooms.put(player.playerId(), roomId);
        room.lobbyRevision++;
        return snapshot(room, recipients(room));
    }

    public synchronized Update ready(UUID playerId, WebSocketSession session, String roomId, boolean ready) {
        GameRoom room = requireMember(playerId, session, roomId);
        GameRoom.Member member = room.members.get(playerId);
        if (member.ready != ready) {
            member.ready = ready;
            room.lobbyRevision++;
        }
        return snapshot(room, recipients(room));
    }

    public synchronized Update leave(UUID playerId, WebSocketSession session, String roomId) {
        return removeMember(requireMember(playerId, session, roomId), playerId, true);
    }

    // Start uses connections -> rooms. Neither capture nor publication reads the database.
    synchronized StartCandidate captureStart(String roomId, WebSocketSession requester) {
        requireMatchAdmission();
        GameRoom room = requireRoom(roomId);
        room.checkStartConditions(room.hostPlayerId, requester);
        Instant now = clock.instant();
        List<ConnectionRegistry.Binding> participants = new ArrayList<>(2);
        for (GameRoom.Member member : room.members.values()) {
            var binding = connections.battleAccess(member.player.playerId(), transport(member), now);
            if (binding == null || member.player != binding.player()
                    || !roomId.equals(playerRooms.get(member.player.playerId()))) {
                throw new AuthFailure(AuthFailure.Code.UNAUTHENTICATED);
            }
            participants.add(binding);
        }
        return new StartCandidate(room, room.lobbyRevision, List.copyOf(participants));
    }

    synchronized void publishMatch(StartCandidate candidate, RoomMatch match, LongSupplier nanoTime) {
        requireMatchAdmission();
        GameRoom room = candidate.room();
        var participants = candidate.participants();
        var playerIds = candidate.playerIds();
        if (rooms.get(room.roomId) != room || room.lobbyRevision != candidate.revision()
                || !List.copyOf(room.members.keySet()).equals(playerIds)
                || match.room != room
                || !match.loop.matches(room.roomId, playerIds)) {
            throw error("INVALID_STATE", "房间或候选战场已改变");
        }
        // Host/difficulty are immutable on a particular room object. Ready, session and indexes can change.
        room.checkStartConditions(room.hostPlayerId, participants.getFirst().session());
        Instant now = clock.instant();
        Instant deadline = participants.getFirst().player().expiresAt();
        for (ConnectionRegistry.Binding binding : participants) {
            UUID playerId = binding.player().playerId();
            if (!room.roomId.equals(playerRooms.get(playerId))
                    || room.members.get(playerId).player != binding.player()
                    || connections.battleAccess(playerId, binding.session(), now) != binding) {
                throw new AuthFailure(AuthFailure.Code.UNAUTHENTICATED);
            }
            if (binding.player().expiresAt().isBefore(deadline)) {
                deadline = binding.player().expiresAt();
            }
        }
        // Reserve a slot for the end of every admitted match, even if the consumer never reads.
        if (matchEvents.size() + reservedEnds + 2 > MATCH_EVENT_CAPACITY
                || deliveries.size() >= MATCH_EVENT_CAPACITY) {
            throw new RejectedExecutionException("Battle result capacity exhausted");
        }
        var started = new MatchEvent.Started(room.roomId, match.loop.matchId, room.difficulty, playerIds);
        long firstStepBase = nanoTime.getAsLong();
        if (!clock.instant().isBefore(deadline)) {
            throw new AuthFailure(AuthFailure.Code.UNAUTHENTICATED);
        }
        match.loop.startAt(firstStepBase);
        room.start(match);
        deliveries.put(match.loop.matchId, new MatchDelivery(room.roomId, match.loop.matchId, participants));
        reservedEnds++;
        appendMatchEvent(started);
        // From this point the task can run. Room observers and the result reader still take this monitor.
        match.state = RoomMatch.State.ACTIVE;
    }

    synchronized RoomMatch currentMatch(String roomId) {
        GameRoom room = rooms.get(roomId);
        return room == null ? null : room.match;
    }

    synchronized MatchDelivery delivery(String matchId) {
        return deliveries.get(matchId);
    }

    synchronized void releaseDelivery(String matchId) {
        deliveries.remove(matchId);
    }

    synchronized int pendingDeliveries() {
        return deliveries.size();
    }

    synchronized void discardStoppedDeliveries() {
        if (acceptingMatches) throw new IllegalStateException("Stop matches before discarding delivery state");
        matchEvents.clear();
        deliveries.clear();
    }

    // Both selection and termination use this check under connections -> rooms.
    synchronized void requireParticipant(RoomMatch match, ConnectionRegistry.Binding binding) {
        if (!isCurrentMatch(match) || !acceptsControl(match.loop, binding, clock.instant())) {
            throw error("INVALID_STATE", "对局、成员或连接资格已失效");
        }
    }

    static final class MatchDelivery {
        private final String roomId;
        private final String matchId;
        private volatile List<ConnectionRegistry.Binding> recipients;
        // End fences even a snapshot already dequeued by the consumer, or queued by a sender.
        volatile boolean ended;

        MatchDelivery(String roomId, String matchId, List<ConnectionRegistry.Binding> recipients) {
            this.roomId = roomId;
            this.matchId = matchId;
            this.recipients = List.copyOf(recipients);
        }
        String roomId() { return roomId; }
        String matchId() { return matchId; }
        List<ConnectionRegistry.Binding> recipients() { return recipients; }
        void replace(UUID playerId, ConnectionRegistry.Binding replacement) {
            recipients = recipients.stream().map(binding -> binding.player().playerId().equals(playerId)
                    ? replacement : binding).toList();
        }
        @Override public String toString() { return "MatchDelivery[" + matchId + "]"; }
    }

    private boolean isCurrentMatch(RoomMatch match) {
        return match != null && rooms.get(match.loop.roomId) == match.room
                && match.room.phase() == RoomPhase.RUNNING && match.room.match == match
                && match.loop.matchId.equals(match.room.matchId());
    }

    synchronized boolean isCurrentLoop(RoomGameLoop loop) {
        RoomMatch match = currentMatch(loop.roomId);
        return isCurrentMatch(match) && match.loop == loop;
    }

    // Under connections -> rooms, for input and step admission. The check runs even with no input.
    boolean participantsEligible(RoomGameLoop loop, Instant now) {
        RoomMatch match = currentMatch(loop.roomId);
        for (var member : match.room.members.values()) {
            var player = member.player;
            var current = connections.binding(player.playerId());
            if (!now.isBefore(player.expiresAt())
                    || (current != null && current.player() != null && current.player() != player)) {
                match.ineligibleReason = MatchEvent.EndReason.PARTICIPANT_INELIGIBLE;
                return false;
            }
            if (transport(member) == null) {
                if (member.reconnectDeadline == null) markOffline(match.room, member);
                if (!now.isBefore(member.reconnectDeadline)) {
                    match.ineligibleReason = MatchEvent.EndReason.RECONNECT_TIMEOUT;
                    return false;
                }
            }
        }
        return true;
    }

    WebSocketSession transport(GameRoom.Member member) {
        return connections.transport(member.player);
    }

    Set<UUID> connectedPlayers(RoomGameLoop loop) {
        return rooms.get(loop.roomId).members.values().stream()
                .filter(member -> transport(member) != null)
                .map(member -> member.player.playerId()).collect(java.util.stream.Collectors.toUnmodifiableSet());
    }

    boolean acceptsControl(RoomGameLoop loop, ConnectionRegistry.Binding binding, Instant now) {
        if (binding == null || binding.player() == null) return false;
        var player = binding.player();
        var room = rooms.get(playerRooms.get(player.playerId()));
        return room != null && loop.roomId.equals(room.roomId)
                && room.members.get(player.playerId()).player == player
                && connections.battleAccess(player.playerId(), binding.session(), now) == binding;
    }

    Instant controlTime() {
        return clock.instant();
    }

    synchronized boolean publishSnapshot(RoomMatch match, RoomGameLoop.TickResult result) {
        if (!isCurrentMatch(match) || result.status() != RoomGameLoop.Status.ADVANCED
                || result.snapshot() == null
                || result.tick() <= (match.settledWorld == null ? 0 : match.settledWorld.getTick())
                || !match.loop.matchId.equals(result.snapshot().getMatchId())
                || result.tick() != result.snapshot().getTick()) {
            return false;
        }
        match.settledWorld = result.snapshot();
        if (matchEvents.size() + reservedEnds >= MATCH_EVENT_CAPACITY) return false;
        appendMatchEvent(new MatchEvent.Snapshot(match.loop.roomId, match.loop.matchId,
                result.tick(), result.snapshot()));
        return true;
    }

    /** 接纳游戏步与自然结束同锁竞争；主动退出先成功则丢弃整个迟到步，不读正在变更的世界。 */
    synchronized MatchScheduler.Task completeStep(RoomMatch match, RoomGameLoop.TickResult result) {
        publishSnapshot(match, result);
        if (result.snapshot() == null || match.settledWorld != result.snapshot() || !isCurrentMatch(match)
                || result.snapshot().getEndReason() == null) return null;
        return endMatch(match, MatchEvent.EndReason.valueOf(result.snapshot().getEndReason().name()));
    }

    synchronized MatchScheduler.Task endMatch(RoomMatch match, MatchEvent.EndReason reason) {
        if (!isCurrentMatch(match)) {
            return null;
        }
        // 在 RUNNING 资源和成员索引清理前可靠取得一次权威结果。
        match.result = MatchResult.from(match, reason, clock.instant());
        retainResult(match);
        match.state = RoomMatch.State.ENDED;
        deliveries.get(match.loop.matchId).ended = true;
        match.room.finish(match.loop.matchId);
        match.loop.stop();
        reservedEnds--;
        appendMatchEvent(new MatchEvent.Ended(match.loop.roomId, match.loop.matchId,
                match.result.finalTick(), reason, match.result));
        removeRoom(match.room);
        return match.task;
    }

    synchronized List<MatchScheduler.Task> endMatchesForShutdown() {
        acceptingMatches = false;
        List<MatchScheduler.Task> tasks = new ArrayList<>();
        for (GameRoom room : new ArrayList<>(rooms.values())) {
            MatchScheduler.Task task = endMatch(room.match, MatchEvent.EndReason.SHUTDOWN);
            if (task != null) {
                tasks.add(task);
            }
        }
        notifyAll();
        return tasks;
    }

    synchronized MatchEvent nextMatchEvent(long timeout, TimeUnit unit) throws InterruptedException {
        // One logical consumer. Waiting releases the monitor; interpretation and I/O belong to the caller.
        long start = System.nanoTime();
        long budget = unit.toNanos(timeout);
        long remaining = budget;
        while (matchEvents.isEmpty() && acceptingMatches && remaining > 0) {
            TimeUnit.NANOSECONDS.timedWait(this, remaining);
            remaining = budget - (System.nanoTime() - start);
        }
        return matchEvents.poll();
    }

    private void appendMatchEvent(MatchEvent event) {
        matchEvents.addLast(event);
        notifyAll();
    }

    private void requireMatchAdmission() {
        if (!acceptingMatches) {
            throw error("INVALID_STATE", "战斗服务正在关闭");
        }
    }

    record StartCandidate(GameRoom room, long revision, List<ConnectionRegistry.Binding> participants) {
        List<UUID> playerIds() {
            return participants.stream().map(binding -> binding.player().playerId()).toList();
        }
    }

    /** Called once for the newly registered transport, under connections -> rooms. */
    synchronized Update connected(ConnectionRegistry.Binding binding, boolean liveTakeover, Instant now) {
        var player = binding.player();
        var room = rooms.get(playerRooms.get(player.playerId()));
        if (room == null) return null;
        var member = room.members.get(player.playerId());
        if (member.player != player) {
            // A different valid login cannot inherit this seat or result.
            sessionRevoked(player.playerId()).run();
            return null;
        }
        if (!liveTakeover && member.reconnectDeadline != null && !now.isBefore(member.reconnectDeadline)) {
            if (room.phase() == RoomPhase.WAITING) {
                lobbyEvents.publishEvent(removeMember(room, player.playerId(), false));
            } else {
                // cancel(false) releases the periodic reservation without waiting for an in-flight step.
                endMatch(room.match, MatchEvent.EndReason.RECONNECT_TIMEOUT).cancel();
            }
            return null;
        }
        if (room.phase() == RoomPhase.RUNNING) {
            if (liveTakeover) room.match.loop.detach(player.playerId());
            deliveries.get(room.matchId()).replace(player.playerId(), binding);
        }
        // The peer already sees this player online during a live takeover.
        return snapshot(room, liveTakeover ? List.of(binding.session()) : recipients(room));
    }

    synchronized void activity(UUID playerId) {
        var room = rooms.get(playerRooms.get(playerId));
        if (room != null) room.members.get(playerId).reconnectDeadline = null;
    }

    synchronized Update disconnected(UUID playerId) {
        var room = rooms.get(playerRooms.get(playerId));
        if (room == null || (room.phase() != RoomPhase.WAITING && room.phase() != RoomPhase.RUNNING)) return null;
        markOffline(room, room.members.get(playerId));
        return snapshot(room, recipients(room));
    }

    private void markOffline(GameRoom room, GameRoom.Member member) {
        if (member.reconnectDeadline == null) member.reconnectDeadline = clock.instant().plusMillis(RECONNECT_GRACE_MS);
        if (room.phase() == RoomPhase.RUNNING) {
            room.match.loop.detach(member.player.playerId());
        } else {
            member.ready = false;
            room.lobbyRevision++;
        }
    }

    public synchronized List<Update> expireDisconnected() {
        retainedResults.values().removeIf(result -> !clock.instant().isBefore(result.deadline()));
        List<Update> updates = new ArrayList<>();
        for (GameRoom room : new ArrayList<>(rooms.values())) {
            if (room.phase() != RoomPhase.WAITING) {
                continue;
            }
            for (GameRoom.Member member : new ArrayList<>(room.members.values())) {
                if (member.reconnectDeadline != null && !clock.instant().isBefore(member.reconnectDeadline)
                        && transport(member) == null) {
                    updates.add(removeMember(room, member.player.playerId(), false));
                    if (!rooms.containsKey(room.roomId)) {
                        break;
                    }
                }
            }
        }
        return updates;
    }

    private Update removeMember(GameRoom room, UUID playerId, boolean confirmLeave) {
        requireWaiting(room);
        // 离开者也收到确认；房主离开时先保存收件人，再清空全部索引。
        List<WebSocketSession> recipients = new ArrayList<>(recipients(room));
        if (!confirmLeave) recipients.remove(connections.find(playerId));
        if (room.hostPlayerId.equals(playerId)) {
            return closeRoom(room, recipients);
        }
        room.members.remove(playerId);
        playerRooms.remove(playerId);
        room.members.get(room.hostPlayerId).ready = false;
        room.lobbyRevision++;
        return snapshot(room, recipients);
    }

    private Update closeRoom(GameRoom room, List<WebSocketSession> recipients) {
        removeRoom(room);
        return snapshot(room, recipients);
    }

    private void removeRoom(GameRoom room) {
        List<UUID> memberIds = List.copyOf(room.members.keySet());
        room.close();
        for (UUID memberId : memberIds) {
            playerRooms.remove(memberId);
        }
        rooms.remove(room.roomId);
    }

    private void requireOutside(UUID playerId) {
        if (playerRooms.containsKey(playerId)) {
            throw error("INVALID_STATE", "玩家已属于一个房间，请先离开或恢复");
        }
    }

    private GameRoom requireRoom(String roomId) {
        GameRoom room = rooms.get(roomId);
        if (room == null) {
            throw error("INVALID_STATE", "房间不存在或已关闭");
        }
        return room;
    }

    private void requireWaiting(GameRoom room) {
        if (room.phase() != RoomPhase.WAITING) {
            throw error("INVALID_STATE", "此大厅操作只允许在等待状态执行");
        }
    }

    private GameRoom requireMember(UUID playerId, WebSocketSession session, String roomId) {
        if (!roomId.equals(playerRooms.get(playerId))) {
            throw error("NOT_IN_ROOM", "玩家不是该房间成员");
        }
        GameRoom room = requireRoom(roomId);
        requireWaiting(room);
        if (session == null || transport(room.members.get(playerId)) != session) {
            throw error("INVALID_STATE", "当前连接无权操作该成员");
        }
        return room;
    }

    private List<WebSocketSession> recipients(GameRoom room) {
        List<WebSocketSession> result = new ArrayList<>();
        for (GameRoom.Member member : room.members.values()) {
            var session = transport(member);
            if (session != null) result.add(session);
        }
        return result;
    }

    private Update snapshot(GameRoom room, List<WebSocketSession> recipients) {
        List<GameRoom.MemberView> members = new ArrayList<>();
        for (GameRoom.Member member : room.members.values()) {
            members.add(new GameRoom.MemberView(member.player.playerId(), member.player.nickname(), member.ready, transport(member) != null));
        }
        GameRoom.State state = new GameRoom.State(room.phase().name(), room.difficulty,
                room.hostPlayerId, room.matchId(), List.copyOf(members), 10_000, HEARTBEAT_TIMEOUT_MS, RECONNECT_GRACE_MS);
        return new Update(room.roomId, state, List.copyOf(recipients));
    }

    record Update(String roomId, GameRoom.State state, List<WebSocketSession> recipients) { }

    // Caller holds connections. A transport close can recover; a lost login session ends the match.
    public synchronized Runnable sessionRevoked(UUID playerId) {
        retainedResults.remove(playerId);
        GameRoom room = rooms.get(playerRooms.get(playerId));
        if (room == null) return () -> { };
        if (room.phase() == RoomPhase.WAITING) {
            lobbyEvents.publishEvent(removeMember(room, playerId, false));
            return () -> { };
        }
        MatchScheduler.Task task = endMatch(room.match, MatchEvent.EndReason.PARTICIPANT_INELIGIBLE);
        return task == null ? () -> { } : task::cancel;
    }

    private void retainResult(RoomMatch match) {
        // Only natural results remain claimable by the original login.
        if (!match.result.leaderboardEligible()) return;
        Instant deadline = clock.instant().plusMillis(RECONNECT_GRACE_MS);
        for (var member : match.room.members.values()) {
            Instant until = member.reconnectDeadline != null && member.reconnectDeadline.isBefore(deadline)
                    ? member.reconnectDeadline : deadline;
            retainedResults.remove(member.player.playerId());
            while (retainedResults.size() >= RESULT_CAPACITY) {
                retainedResults.remove(retainedResults.keySet().iterator().next());
            }
            retainedResults.put(member.player.playerId(), new RetainedResult(match.loop.roomId, member.player.sessionId(),
                    until, match.result));
        }
    }

    synchronized MatchEvent.Ended retainedEnd(AuthenticatedPlayer player) {
        RetainedResult retained = retainedResults.get(player.playerId());
        if (retained == null || !retained.sessionId().equals(player.sessionId())
                || !clock.instant().isBefore(retained.deadline())) return null;
        MatchResult result = retained.result();
        return new MatchEvent.Ended(retained.roomId(), result.matchId(), result.finalTick(), result.reason(), result);
    }

    synchronized int retainedResultCount() { return retainedResults.size(); }

    private record RetainedResult(String roomId, UUID sessionId, Instant deadline, MatchResult result) { }

    static RoomException error(String code, String message) {
        return new RoomException(code, message);
    }

    static final class RoomException extends RuntimeException {
        final String code;

        RoomException(String code, String message) {
            super(message);
            this.code = code;
        }
    }
}

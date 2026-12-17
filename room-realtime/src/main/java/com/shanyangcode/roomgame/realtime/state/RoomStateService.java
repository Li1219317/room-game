package com.shanyangcode.roomgame.realtime.state;

import cn.hutool.core.util.StrUtil;
import com.shanyangcode.roomgame.realtime.entity.RoomMember;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;

/**
 * 对局状态服务 —— 本模块唯一的「权威状态」读写入口
 *
 * 为什么状态放 Redis 而不是 MySQL / 本地内存：
 * 1. 落子校验要原子：多节点同时收到请求时，靠 MySQL 行锁太慢，靠本地内存又跨不了节点，Redis + Lua 天然串行且无锁
 * 2. 断线重连要快：Redis 里存的是完整棋盘快照，重连一次 GET 就能恢复，不需要回放
 * 3. 本地内存只存「本机有哪些连接」，这是节点私有数据，不能跨节点共享
 */
@Slf4j
@Service
public class RoomStateService {

    public static final String STATUS_WAITING = "WAITING";
    public static final String STATUS_PLAYING = "PLAYING";
    public static final String STATUS_FINISHED = "FINISHED";

    private static final int BOARD_SIZE = 15;
    private static final int CELL_COUNT = BOARD_SIZE * BOARD_SIZE;
    /** 空棋盘：225 个 '0' */
    private static final String EMPTY_BOARD = buildEmptyBoard();

    /** 落子 Lua：校验 + 写入 + 自增序号 + 判定五连，全部在一个原子操作里完成 */
    private static final String MOVE_LUA =
            "local key = KEYS[1]\n" +
            "local uid = ARGV[1]\n" +
            "local pos = tonumber(ARGV[2])\n" +
            "local color = ARGV[3]\n" +
            "local nextUid = ARGV[4]\n" +
            "\n" +
            "local status = redis.call('HGET', key, 'status')\n" +
            "if status ~= 'PLAYING' then return {-1, 0} end\n" +
            "local turn = redis.call('HGET', key, 'turnUserId')\n" +
            "if turn ~= uid then return {-2, 0} end\n" +
            "local board = redis.call('HGET', key, 'board')\n" +
            "if not board then return {-3, 0} end\n" +
            "if string.sub(board, pos + 1, pos + 1) ~= '0' then return {-3, 0} end\n" +
            "\n" +
            "board = string.sub(board, 1, pos) .. color .. string.sub(board, pos + 2)\n" +
            "redis.call('HSET', key, 'board', board, 'lastMove', pos)\n" +
            "local seq = redis.call('HINCRBY', key, 'seq', 1)\n" +
            "\n" +
            "local size = " + BOARD_SIZE + "\n" +
            "local row = math.floor(pos / size)\n" +
            "local col = pos % size\n" +
            "local dirs = {{0, 1}, {1, 0}, {1, 1}, {1, -1}}\n" +
            "local win = false\n" +
            "for i = 1, 4 do\n" +
            "  local dr = dirs[i][1]\n" +
            "  local dc = dirs[i][2]\n" +
            "  local count = 1\n" +
            "  local r = row + dr\n" +
            "  local c = col + dc\n" +
            "  while r >= 0 and r < size and c >= 0 and c < size and string.sub(board, r * size + c + 1, r * size + c + 1) == color do\n" +
            "    count = count + 1\n" +
            "    r = r + dr\n" +
            "    c = c + dc\n" +
            "  end\n" +
            "  r = row - dr\n" +
            "  c = col - dc\n" +
            "  while r >= 0 and r < size and c >= 0 and c < size and string.sub(board, r * size + c + 1, r * size + c + 1) == color do\n" +
            "    count = count + 1\n" +
            "    r = r - dr\n" +
            "    c = c - dc\n" +
            "  end\n" +
            "  if count >= 5 then win = true break end\n" +
            "end\n" +
            "\n" +
            "if win then\n" +
            "  redis.call('HSET', key, 'status', 'FINISHED', 'winner', uid, 'turnUserId', '')\n" +
            "  return {seq, 1}\n" +
            "end\n" +
            "redis.call('HSET', key, 'turnUserId', nextUid)\n" +
            "return {seq, 0}";

    private static final DefaultRedisScript<List> MOVE_SCRIPT = new DefaultRedisScript<>();

    static {
        MOVE_SCRIPT.setScriptText(MOVE_LUA);
        MOVE_SCRIPT.setResultType(List.class);
    }

    @Resource(name = "stringRedisTemplate")
    private StringRedisTemplate redisTemplate;

    /**
     * 首次进入房间时初始化状态。用 HSETNX 逐字段写入，天然幂等：
     * 两个玩家同时从不同节点进来也不会互相覆盖
     */
    public RoomSnapshot ensureState(Long roomId, List<RoomMember> members) {
        String key = RoomKeys.state(roomId);
        RoomMember black = null;
        RoomMember white = null;
        for (RoomMember m : members) {
            if (m.getSeat() != null && m.getSeat() == 1) {
                black = m;
            } else if (m.getSeat() != null && m.getSeat() == 2) {
                white = m;
            }
        }

        Map<String, String> init = new LinkedHashMap<>();
        init.put("roomId", String.valueOf(roomId));
        init.put("status", white == null ? STATUS_WAITING : STATUS_PLAYING);
        init.put("board", EMPTY_BOARD);
        init.put("turnUserId", black == null ? "" : String.valueOf(black.getUserId()));
        init.put("blackUserId", black == null ? "" : String.valueOf(black.getUserId()));
        init.put("blackName", black == null ? "" : black.getNickname());
        init.put("whiteUserId", white == null ? "" : String.valueOf(white.getUserId()));
        init.put("whiteName", white == null ? "" : white.getNickname());
        init.put("winner", "");
        init.put("seq", "0");
        init.put("lastMove", "-1");

        init.forEach((field, value) -> redisTemplate.opsForHash().putIfAbsent(key, field, value));

        // 座位信息以 MySQL 为准，这里要覆盖写：黑方先进房时白方座位还不存在，
        // 若只用 HSETNX，后加入的白方永远补不进 Redis，会表现为「白方一直不在线、对局不开局」
        if (black != null) {
            redisTemplate.opsForHash().put(key, "blackUserId", String.valueOf(black.getUserId()));
            redisTemplate.opsForHash().put(key, "blackName", black.getNickname() == null ? "" : black.getNickname());
        }
        if (white != null) {
            redisTemplate.opsForHash().put(key, "whiteUserId", String.valueOf(white.getUserId()));
            redisTemplate.opsForHash().put(key, "whiteName", white.getNickname() == null ? "" : white.getNickname());
        }
        // 房间状态给个兜底过期时间，防止异常房间长期占用内存
        redisTemplate.expire(key, 24, TimeUnit.HOURS);
        return snapshot(roomId);
    }

    /**
     * 读取完整快照，房间不存在或已过期时返回 null
     */
    public RoomSnapshot snapshot(Long roomId) {
        Map<Object, Object> map = redisTemplate.opsForHash().entries(RoomKeys.state(roomId));
        if (map == null || map.isEmpty()) {
            return null;
        }
        RoomSnapshot s = new RoomSnapshot();
        s.setRoomId(str(map, "roomId"));
        s.setStatus(str(map, "status"));
        s.setBoard(str(map, "board"));
        s.setTurnUserId(str(map, "turnUserId"));
        s.setBlackUserId(str(map, "blackUserId"));
        s.setWhiteUserId(str(map, "whiteUserId"));
        s.setBlackName(str(map, "blackName"));
        s.setWhiteName(str(map, "whiteName"));
        s.setWinner(str(map, "winner"));
        s.setSeq(intVal(map, "seq"));
        s.setLastMove(intVal(map, "lastMove"));

        Set<String> online = redisTemplate.opsForSet().members(RoomKeys.online(roomId));
        s.setOnlineUserIds(online == null ? new ArrayList<>() : new ArrayList<>(online));
        return s;
    }

    /**
     * 标记玩家在线，返回「这局是否刚刚开始」
     * 两人都到位时把状态从 WAITING 推到 PLAYING，并本地发一条开局事件
     */
    public boolean markOnline(Long roomId, String userId) {
        redisTemplate.opsForSet().add(RoomKeys.online(roomId), userId);
        Long onlineCount = redisTemplate.opsForSet().size(RoomKeys.online(roomId));

        Map<Object, Object> map = redisTemplate.opsForHash().entries(RoomKeys.state(roomId));
        String status = str(map, "status");
        String whiteUserId = str(map, "whiteUserId");

        boolean bothSeated = StrUtil.isNotBlank(whiteUserId);
        boolean bothOnline = onlineCount != null && onlineCount >= 2;
        // 判定「刚刚开局」：两人在位、都在线，且这局还没有任何落子（seq=0）。
        // 这样无论是「先进 WS 再来人」还是「房间已满两人后再连 WS」都能触发一次 GAME_START
        if (bothSeated && bothOnline && intVal(map, "seq") == 0
                && (STATUS_WAITING.equals(status) || STATUS_PLAYING.equals(status))) {
            redisTemplate.opsForHash().put(RoomKeys.state(roomId), "status", STATUS_PLAYING);
            redisTemplate.opsForHash().put(RoomKeys.state(roomId), "turnUserId", str(map, "blackUserId"));
            redisTemplate.opsForHash().increment(RoomKeys.state(roomId), "seq", 1);
            log.info("房间 {} 双方就位，对局开始", roomId);
            return true;
        }
        return false;
    }

    public void markOffline(Long roomId, String userId) {
        redisTemplate.opsForSet().remove(RoomKeys.online(roomId), userId);
    }

    /**
     * 落子（原子）。返回 num[0]=序号或错误码（-1 未开始/-2 未轮到/-3 位置被占），num[1]=1 表示五连获胜
     */
    public long[] tryMove(Long roomId, String userId, String color, int position, String nextUserId) {
        List<String> keys = Collections.singletonList(RoomKeys.state(roomId));
        List<?> result = redisTemplate.execute(MOVE_SCRIPT, keys,
                userId, String.valueOf(position), color, nextUserId);
        if (result == null || result.size() < 2) {
            return new long[]{-1, 0};
        }
        return new long[]{toLong(result.get(0)), toLong(result.get(1))};
    }

    private static long toLong(Object value) {
        return value instanceof Number ? ((Number) value).longValue() : Long.parseLong(String.valueOf(value));
    }

    private static String str(Map<Object, Object> map, String field) {
        Object value = map == null ? null : map.get(field);
        return value == null ? "" : String.valueOf(value);
    }

    private static Integer intVal(Map<Object, Object> map, String field) {
        String value = str(map, field);
        return value.isEmpty() ? 0 : Integer.parseInt(value);
    }

    /** 供外部校验坐标范围 */
    public static boolean validPosition(int x, int y) {
        return x >= 0 && x < BOARD_SIZE && y >= 0 && y < BOARD_SIZE;
    }

    /** 二维坐标转一维下标：board 字符串下标 = y * 15 + x */
    public static int position(int x, int y) {
        return y * BOARD_SIZE + x;
    }

    private static String buildEmptyBoard() {
        char[] cells = new char[CELL_COUNT];
        Arrays.fill(cells, '0');
        return new String(cells);
    }
}

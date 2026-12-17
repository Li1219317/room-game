package com.shanyangcode.roomgame.service.biz;

import cn.hutool.core.lang.Snowflake;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.shanyangcode.roomgame.service.common.BizException;
import com.shanyangcode.roomgame.service.entity.GameUser;
import com.shanyangcode.roomgame.service.entity.Room;
import com.shanyangcode.roomgame.service.entity.RoomMember;
import com.shanyangcode.roomgame.service.mapper.GameUserMapper;
import com.shanyangcode.roomgame.service.mapper.RoomMapper;
import com.shanyangcode.roomgame.service.mapper.RoomMemberMapper;
import com.shanyangcode.roomgame.service.vo.MemberVO;
import com.shanyangcode.roomgame.service.vo.RoomDetailVO;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.annotation.Resource;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

/**
 * 房间业务：只负责 MySQL 中的房间与座位数据
 * 对局状态（棋盘/回合/胜负）不在这里维护，实时服务独占 Redis 中的状态，避免两处写入互相覆盖
 */
@Slf4j
@Service
public class RoomService {

    /** 去掉易混淆的 0/O/1/I，方便口头念房间码 */
    private static final char[] CODE_CHARS = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789".toCharArray();
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final int MAX_PLAYERS = 2;
    private static final int STATUS_PLAYING = 1;

    @Resource
    private RoomMapper roomMapper;

    @Resource
    private RoomMemberMapper roomMemberMapper;

    @Resource
    private GameUserMapper gameUserMapper;

    @Resource
    private Snowflake snowflake;

    /**
     * 建房：创建者直接坐黑棋（先手），房间状态为等待
     */
    @Transactional(rollbackFor = Exception.class)
    public RoomDetailVO createRoom(Long userId, String name) {
        GameUser user = requireUser(userId);

        String roomName = name == null || name.trim().isEmpty()
                ? user.getNickname() + "的房间" : name.trim();

        Room room = new Room();
        room.setId(snowflake.nextId());
        room.setRoomCode(generateUniqueCode());
        room.setName(roomName);
        room.setOwnerId(userId);
        room.setStatus(0);
        room.setCreateTime(new Date());
        room.setUpdateTime(new Date());
        roomMapper.insert(room);

        insertMember(room.getId(), userId, 1, user.getNickname());
        log.info("房间创建成功: roomId={}, roomCode={}, ownerId={}", room.getId(), room.getRoomCode(), userId);
        return buildDetail(room);
    }

    /**
     * 加入房间：幂等（已在房间内直接返回），满 2 人时自动把房间置为对局中
     */
    @Transactional(rollbackFor = Exception.class)
    public RoomDetailVO joinRoom(Long userId, String roomCode) {
        String code = roomCode == null ? "" : roomCode.trim().toUpperCase();
        if (code.isEmpty()) {
            throw new BizException("房间码不能为空");
        }
        Room room = roomMapper.selectOne(Wrappers.<Room>lambdaQuery().eq(Room::getRoomCode, code));
        if (room == null) {
            throw new BizException("房间不存在，请检查房间码");
        }

        GameUser user = requireUser(userId);

        // 幂等：重复点加入不应该报错，也不应该占两个座位
        RoomMember exists = roomMemberMapper.selectOne(Wrappers.<RoomMember>lambdaQuery()
                .eq(RoomMember::getRoomId, room.getId())
                .eq(RoomMember::getUserId, userId));
        if (exists != null) {
            return buildDetail(room);
        }

        Long count = roomMemberMapper.selectCount(Wrappers.<RoomMember>lambdaQuery()
                .eq(RoomMember::getRoomId, room.getId()));
        if (count != null && count >= MAX_PLAYERS) {
            throw new BizException("房间已满，换一个房间码试试");
        }

        int seat = (int) (count == null ? 0 : count) + 1;
        try {
            insertMember(room.getId(), userId, seat, user.getNickname());
        } catch (DuplicateKeyException e) {
            // 并发加入时由 (room_id, seat) 唯一索引兜底，先查后插只是快速失败优化
            throw new BizException("房间已满，换一个房间码试试");
        }

        if (seat == MAX_PLAYERS) {
            room.setStatus(STATUS_PLAYING);
            room.setUpdateTime(new Date());
            roomMapper.updateById(room);
        }
        log.info("玩家加入房间: roomId={}, userId={}, seat={}", room.getId(), userId, seat);
        return buildDetail(room);
    }

    /**
     * 房间详情：前端进入房间页时拉一次，用于展示座位和房间码
     */
    public RoomDetailVO getRoom(Long roomId) {
        Room room = roomMapper.selectById(roomId);
        if (room == null) {
            throw new BizException("房间不存在");
        }
        return buildDetail(room);
    }

    // ==================== 以下为内部辅助方法 ====================

    private GameUser requireUser(Long userId) {
        GameUser user = gameUserMapper.selectById(userId);
        if (user == null) {
            throw new BizException(401, "玩家不存在，请重新登录");
        }
        return user;
    }

    private void insertMember(Long roomId, Long userId, int seat, String nickname) {
        RoomMember member = new RoomMember();
        member.setId(snowflake.nextId());
        member.setRoomId(roomId);
        member.setUserId(userId);
        member.setSeat(seat);
        member.setNickname(nickname);
        member.setCreateTime(new Date());
        roomMemberMapper.insert(member);
    }

    /**
     * 生成房间码：先查后插 + 唯一索引兜底，最多重试 5 次
     */
    private String generateUniqueCode() {
        for (int i = 0; i < 5; i++) {
            String code = randomCode();
            Long exists = roomMapper.selectCount(Wrappers.<Room>lambdaQuery().eq(Room::getRoomCode, code));
            if (exists == null || exists == 0) {
                return code;
            }
        }
        throw new BizException("房间码生成失败，请重试");
    }

    private String randomCode() {
        StringBuilder sb = new StringBuilder(6);
        for (int i = 0; i < 6; i++) {
            sb.append(CODE_CHARS[RANDOM.nextInt(CODE_CHARS.length)]);
        }
        return sb.toString();
    }

    private RoomDetailVO buildDetail(Room room) {
        List<RoomMember> members = roomMemberMapper.selectList(Wrappers.<RoomMember>lambdaQuery()
                .eq(RoomMember::getRoomId, room.getId())
                .orderByAsc(RoomMember::getSeat));

        RoomDetailVO vo = new RoomDetailVO();
        vo.setId(String.valueOf(room.getId()));
        vo.setRoomCode(room.getRoomCode());
        vo.setName(room.getName());
        vo.setStatus(room.getStatus());
        vo.setOwnerId(String.valueOf(room.getOwnerId()));

        List<MemberVO> memberVOS = new ArrayList<>();
        for (RoomMember member : members) {
            MemberVO m = new MemberVO();
            m.setUserId(String.valueOf(member.getUserId()));
            m.setNickname(member.getNickname());
            m.setSeat(member.getSeat());
            memberVOS.add(m);
            if (member.getSeat() == 1) {
                vo.setBlackUserId(String.valueOf(member.getUserId()));
            } else if (member.getSeat() == 2) {
                vo.setWhiteUserId(String.valueOf(member.getUserId()));
            }
        }
        vo.setMembers(memberVOS);
        return vo;
    }
}

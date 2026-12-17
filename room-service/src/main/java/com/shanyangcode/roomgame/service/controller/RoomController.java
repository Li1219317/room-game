package com.shanyangcode.roomgame.service.controller;

import com.shanyangcode.roomgame.service.common.Result;
import com.shanyangcode.roomgame.service.dto.CreateRoomRequest;
import com.shanyangcode.roomgame.service.dto.JoinRoomRequest;
import com.shanyangcode.roomgame.service.biz.RoomService;
import com.shanyangcode.roomgame.service.vo.RoomDetailVO;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import javax.annotation.Resource;

/**
 * 房间接口。用户身份统一取网关注入的 X-User-Id，请求体里不接受 userId，从源头防止水平越权
 */
@RestController
@RequestMapping("/api/v1/room")
public class RoomController {

    @Resource
    private RoomService roomService;

    @PostMapping
    public Result<RoomDetailVO> create(@RequestHeader("X-User-Id") Long userId,
                                       @RequestBody(required = false) CreateRoomRequest request) {
        String name = request == null ? null : request.getName();
        return Result.success(roomService.createRoom(userId, name));
    }

    @PostMapping("/join")
    public Result<RoomDetailVO> join(@RequestHeader("X-User-Id") Long userId,
                                     @RequestBody JoinRoomRequest request) {
        return Result.success(roomService.joinRoom(userId, request.getRoomCode()));
    }

    @GetMapping("/{id}")
    public Result<RoomDetailVO> detail(@PathVariable("id") Long id) {
        return Result.success(roomService.getRoom(id));
    }
}

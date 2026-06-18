package com.example.smartlab.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.example.smartlab.entity.IotSeat;
import com.example.smartlab.entity.IotUser;
import com.example.smartlab.mapper.IotSeatMapper;
import com.example.smartlab.service.IotSeatService;
import com.example.smartlab.service.IotUserService;
import com.example.smartlab.support.AppTime;
import com.example.smartlab.vo.SeatOverviewVO;
import java.util.List;
import org.springframework.stereotype.Service;

@Service
public class IotSeatServiceImpl extends ServiceImpl<IotSeatMapper, IotSeat> implements IotSeatService {

    private static final String TEMP_USER_CODE = "V0001";
    private static final String TEMP_USER_NAME = "临时使用者";

    private final IotUserService iotUserService;

    public IotSeatServiceImpl(IotUserService iotUserService) {
        this.iotUserService = iotUserService;
    }

    @Override
    public List<IotSeat> listOccupiedSeats() {
        return list(new LambdaQueryWrapper<IotSeat>()
                .eq(IotSeat::getSeatStatus, "occupied")
                .orderByAsc(IotSeat::getId));
    }

    @Override
    public List<IotSeat> listByCurrentUserId(Long userId) {
        return list(new LambdaQueryWrapper<IotSeat>()
                .eq(IotSeat::getCurrentUserId, userId)
                .orderByAsc(IotSeat::getId));
    }

    @Override
    public List<SeatOverviewVO> listSeatOverview() {
        repairPowerOnSeatTracking();
        return baseMapper.selectSeatOverview();
    }

    private void repairPowerOnSeatTracking() {
        IotUser tempUser = null;
        List<IotSeat> powerOnSeats = list(new LambdaQueryWrapper<IotSeat>()
                .eq(IotSeat::getPowerStatus, "on"));
        for (IotSeat seat : powerOnSeats) {
            boolean changed = false;
            if (!"occupied".equalsIgnoreCase(seat.getSeatStatus())) {
                seat.setSeatStatus("occupied");
                changed = true;
            }
            if (seat.getCurrentUserId() == null) {
                if (tempUser == null) {
                    tempUser = resolveTemporaryUser();
                }
                seat.setCurrentUserId(tempUser.getId());
                changed = true;
            }
            if (seat.getCurrentSessionStartedAt() == null) {
                seat.setCurrentSessionStartedAt(AppTime.now());
                changed = true;
            }
            if (changed) {
                updateById(seat);
            }
        }
    }

    private IotUser resolveTemporaryUser() {
        IotUser tempUser = iotUserService.getOne(new LambdaQueryWrapper<IotUser>()
                .eq(IotUser::getUserCode, TEMP_USER_CODE)
                .last("LIMIT 1"), false);
        if (tempUser != null) {
            return tempUser;
        }

        tempUser = new IotUser();
        tempUser.setUserCode(TEMP_USER_CODE);
        tempUser.setFullName(TEMP_USER_NAME);
        tempUser.setIdentityStatus("visitor");
        tempUser.setRemark("system temporary user");
        iotUserService.save(tempUser);
        return tempUser;
    }

}

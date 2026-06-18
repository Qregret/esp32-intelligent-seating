package com.example.smartlab.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.smartlab.entity.IotSeat;
import com.example.smartlab.entity.IotSeatSession;
import com.example.smartlab.entity.IotUser;
import com.example.smartlab.service.IotSeatService;
import com.example.smartlab.service.IotSeatSessionService;
import com.example.smartlab.service.IotUserService;
import com.example.smartlab.vo.StreamEventVO;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Locale;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;

@Component
public class Esp32CamStreamEventListener {

    private static final Logger log = LoggerFactory.getLogger(Esp32CamStreamEventListener.class);
    private static final String TEMP_USER_NAME = "\u4e34\u65f6\u4f7f\u7528\u8005";

    private final Esp32CamAuthServiceImpl esp32CamAuthService;
    private final IotSeatService iotSeatService;
    private final IotSeatSessionService iotSeatSessionService;
    private final IotUserService iotUserService;

    public Esp32CamStreamEventListener(Esp32CamAuthServiceImpl esp32CamAuthService,
                                       IotSeatService iotSeatService,
                                       IotSeatSessionService iotSeatSessionService,
                                       IotUserService iotUserService) {
        this.esp32CamAuthService = esp32CamAuthService;
        this.iotSeatService = iotSeatService;
        this.iotSeatSessionService = iotSeatSessionService;
        this.iotUserService = iotUserService;
    }

    @Async
    @EventListener
    public void onStreamEvent(StreamEventVO event) {
        if (event == null || event.getEventType() == null) {
            return;
        }
        if (!"seat-powered-off".equals(event.getEventType())
                && !"seat-session-finished".equals(event.getEventType())) {
            return;
        }

        try {
            Object payload = event.getPayload();
            if (payload instanceof IotSeat seat) {
                handleSeatPoweredOff(seat);
            } else if (payload instanceof IotSeatSession session) {
                handleSessionFinished(session);
            }
        } catch (Exception exception) {
            log.warn("[ESP32CAM] Consume info publish failed: {}", exception.getMessage(), exception);
        }
    }

    public void notifyEsp32ConsumeInfo(IotSeat seat, BigDecimal chargeAmount, IotUser currentUser) {
        if (seat == null) {
            return;
        }
        String duration = "00:00:00";
        if (seat.getCurrentSessionStartedAt() != null) {
            int seconds = (int) Duration.between(seat.getCurrentSessionStartedAt(), LocalDateTime.now()).getSeconds();
            duration = formatDuration(Math.max(seconds, 0));
        }
        esp32CamAuthService.publishConsumeInfo(resolveSeatCode(seat), resolveUserName(currentUser), duration,
                formatAmount(chargeAmount));
    }

    private void handleSeatPoweredOff(IotSeat seat) {
        IotSeatSession lastSession = iotSeatSessionService.getOne(
                new LambdaQueryWrapper<IotSeatSession>()
                        .eq(IotSeatSession::getSeatId, seat.getId())
                        .eq(IotSeatSession::getSessionStatus, "finished")
                        .orderByDesc(IotSeatSession::getEndedAt)
                        .last("LIMIT 1"),
                false);

        if (lastSession == null) {
            esp32CamAuthService.publishConsumeInfo(resolveSeatCode(seat), "\u65e0\u4eba", "00:00:00", "0.00");
            return;
        }
        handleSessionFinished(lastSession);
    }

    private void handleSessionFinished(IotSeatSession session) {
        IotSeat seat = session.getSeatId() == null ? null : iotSeatService.getById(session.getSeatId());
        IotUser user = session.getUserId() == null ? null : iotUserService.getById(session.getUserId());

        esp32CamAuthService.publishConsumeInfo(
                seat == null ? "Unknown" : resolveSeatCode(seat),
                resolveUserName(user),
                formatDuration(session.getDurationSeconds()),
                formatAmount(session.getChargeAmount()));
    }

    private String resolveSeatCode(IotSeat seat) {
        if (seat.getSeatCode() != null && !seat.getSeatCode().isBlank()) {
            return seat.getSeatCode();
        }
        return "Seat-" + seat.getId();
    }

    private String resolveUserName(IotUser user) {
        if (user != null && user.getFullName() != null && !user.getFullName().isBlank()) {
            return user.getFullName();
        }
        return TEMP_USER_NAME;
    }

    private String formatDuration(Integer durationSeconds) {
        int seconds = durationSeconds == null ? 0 : Math.max(durationSeconds, 0);
        int hours = seconds / 3600;
        int minutes = (seconds % 3600) / 60;
        int remain = seconds % 60;
        return String.format(Locale.ROOT, "%02d:%02d:%02d", hours, minutes, remain);
    }

    private String formatAmount(BigDecimal amount) {
        if (amount == null) {
            return "0.00";
        }
        return amount.setScale(2, RoundingMode.HALF_UP).toPlainString();
    }
}

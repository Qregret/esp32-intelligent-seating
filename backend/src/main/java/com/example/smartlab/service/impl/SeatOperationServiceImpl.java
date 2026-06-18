package com.example.smartlab.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.example.smartlab.dto.FinishSeatSessionRequest;
import com.example.smartlab.dto.SeatPowerRequest;
import com.example.smartlab.dto.SeatStateSyncItem;
import com.example.smartlab.dto.SeatStateSyncRequest;
import com.example.smartlab.entity.IotAuthEvent;
import com.example.smartlab.entity.IotSeat;
import com.example.smartlab.entity.IotSeatSession;
import com.example.smartlab.entity.IotUser;
import com.example.smartlab.service.IotAuthEventService;
import com.example.smartlab.service.IotRelayActionService;
import com.example.smartlab.service.IotSeatService;
import com.example.smartlab.service.IotSeatSessionService;
import com.example.smartlab.service.IotSystemLogService;
import com.example.smartlab.service.IotUserService;
import com.example.smartlab.service.MqttDeviceCommandService;
import com.example.smartlab.service.SeatOperationService;
import com.example.smartlab.service.SeatSessionOperationService;
import com.example.smartlab.support.AppTime;
import com.example.smartlab.service.StreamService;
import com.example.smartlab.vo.AuthEventDetailVO;
import com.example.smartlab.vo.StreamEventVO;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SeatOperationServiceImpl implements SeatOperationService {

    private static final String TEMP_USER_CODE = "V0001";
    private static final String TEMP_USER_NAME = "\u4e34\u65f6\u4f7f\u7528\u8005";
    private static final BigDecimal MAX_CHARGE_AMOUNT = new BigDecimal("24.00");

    private final IotSeatService iotSeatService;
    private final IotSeatSessionService iotSeatSessionService;
    private final SeatSessionOperationService seatSessionOperationService;
    private final IotRelayActionService iotRelayActionService;
    private final IotSystemLogService iotSystemLogService;
    private final StreamService streamService;
    private final MqttDeviceCommandService mqttDeviceCommandService;
    private final IotUserService iotUserService;
    private final IotAuthEventService iotAuthEventService;

    public SeatOperationServiceImpl(IotSeatService iotSeatService,
                                    IotSeatSessionService iotSeatSessionService,
                                    SeatSessionOperationService seatSessionOperationService,
                                    IotRelayActionService iotRelayActionService,
                                    IotSystemLogService iotSystemLogService,
                                    StreamService streamService,
                                    MqttDeviceCommandService mqttDeviceCommandService,
                                    IotUserService iotUserService,
                                    IotAuthEventService iotAuthEventService) {
        this.iotSeatService = iotSeatService;
        this.iotSeatSessionService = iotSeatSessionService;
        this.seatSessionOperationService = seatSessionOperationService;
        this.iotRelayActionService = iotRelayActionService;
        this.iotSystemLogService = iotSystemLogService;
        this.streamService = streamService;
        this.mqttDeviceCommandService = mqttDeviceCommandService;
        this.iotUserService = iotUserService;
        this.iotAuthEventService = iotAuthEventService;
    }

    @Override
    public IotSeat powerOn(Long seatId, SeatPowerRequest request) {
        IotSeat seat = requireSeat(seatId);
        String source = request == null ? "manual_control" : defaultText(request.getSource(), "manual_control");
        String remark = request == null ? "" : defaultText(request.getRemark(), "");
        IotUser currentUser = resolveRequestedUser(request);
        if (currentUser == null) {
            currentUser = resolveLatestAuthenticatedUser();
        }
        if (currentUser == null) {
            currentUser = resolveTemporaryUser();
        }

        LocalDateTime startedAt = AppTime.now();

        seat.setPowerStatus("on");
        seat.setSeatStatus("occupied");
        seat.setCurrentUserId(currentUser.getId());
        seat.setCurrentSessionStartedAt(startedAt);
        updateSeatStateFields(seat);

        markAuthEventConsumed(request, seat.getId(), currentUser.getId());
        markLatestAuthEventConsumed(request, seat.getId(), currentUser.getId());

        mqttDeviceCommandService.publishSeatPowerCommand(seat, true, source, remark);

        iotRelayActionService.recordAction(seat.getId(), seat.getRelayDeviceId(), seat.getRelayChannel(),
                "power_on", source, "success", remark);

        iotSystemLogService.recordLog(
                seat.getRelayDeviceId(),
                seat.getId(),
                currentUser.getId(),
                "GPIO",
                "info",
                resolveSeatLabel(seat) + "\u5f00\u542f\uff0c\u4f7f\u7528\u8005\uff1a" + currentUser.getFullName(),
                "{\"action\":\"power_on\",\"source\":\"" + source + "\",\"userName\":\"" + currentUser.getFullName()
                        + "\",\"startedAt\":\"" + startedAt + "\"}");

        streamService.publish(new StreamEventVO("seat-powered-on", seat, AppTime.now()));
        return seat;
    }

    @Override
    public IotSeat powerOff(Long seatId, SeatPowerRequest request) {
        IotSeat seat = requireSeat(seatId);
        String source = request == null ? "manual_control" : defaultText(request.getSource(), "manual_control");
        String remark = request == null ? "" : defaultText(request.getRemark(), "");
        IotUser currentUser = resolveSeatUser(seat);
        if (currentUser == null && seat.getCurrentSessionStartedAt() != null) {
            currentUser = resolveTemporaryUser();
        }

        BigDecimal chargeAmount = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        if (seat.getCurrentSessionStartedAt() != null) {
            chargeAmount = calculateChargeAmount(seat.getCurrentSessionStartedAt(), seat.getHourlyRate());
        }

        seat.setPowerStatus("off");
        seat.setSeatStatus("idle");
        seat.setCurrentUserId(null);
        seat.setCurrentSessionStartedAt(null);
        updateSeatStateFields(seat);

        mqttDeviceCommandService.publishSeatPowerCommand(seat, false, source, remark);

        iotRelayActionService.recordAction(seat.getId(), seat.getRelayDeviceId(), seat.getRelayChannel(),
                "power_off", source, "success", remark);

        iotSystemLogService.recordLog(
                seat.getRelayDeviceId(),
                seat.getId(),
                request == null ? null : request.getUserId(),
                "GPIO",
                "info",
                resolveSeatLabel(seat) + "\u5173\u95ed\uff0c\u4f7f\u7528\u8005\uff1a" + resolveUserName(currentUser)
                        + "\uff0c\u6d88\u8d39\u91d1\u989d\uff1a" + formatAmount(chargeAmount) + "\u5143",
                "{\"action\":\"power_off\",\"source\":\"" + source + "\",\"userName\":\"" + resolveUserName(currentUser)
                        + "\",\"chargeAmount\":\"" + formatAmount(chargeAmount) + "\"}");

        streamService.publish(new StreamEventVO("seat-powered-off", seat, AppTime.now()));
        return seat;
    }

    @Override
    public List<IotSeat> syncStates(SeatStateSyncRequest request) {
        if (request == null || request.getSeats() == null || request.getSeats().isEmpty()) {
            throw new IllegalArgumentException("Seat state payload is empty");
        }

        List<IotSeat> updatedSeats = new ArrayList<>();

        for (SeatStateSyncItem item : request.getSeats()) {
            IotSeat seat = requireSeat(item);
            boolean occupied = item.resolveOccupied();
            String targetPowerStatus = occupied ? "on" : "off";
            String targetSeatStatus = occupied ? "occupied" : "idle";
            boolean changed = !targetPowerStatus.equalsIgnoreCase(defaultText(seat.getPowerStatus(), ""))
                    || !targetSeatStatus.equalsIgnoreCase(defaultText(seat.getSeatStatus(), ""));

            IotUser currentUser = resolveSeatUser(seat);

            if (occupied) {
                if (currentUser == null) {
                    currentUser = resolveTemporaryUser();
                }
                seat.setPowerStatus("on");
                seat.setSeatStatus("occupied");
                seat.setCurrentUserId(currentUser.getId());
                if (seat.getCurrentSessionStartedAt() == null) {
                    seat.setCurrentSessionStartedAt(AppTime.now());
                }
            } else {
                seat.setPowerStatus("off");
                seat.setSeatStatus("idle");
                seat.setCurrentUserId(null);
                seat.setCurrentSessionStartedAt(null);
            }
            updateSeatStateFields(seat);

            updatedSeats.add(seat);

            if (!changed) {
                continue;
            }

            streamService.publish(new StreamEventVO(occupied ? "seat-powered-on" : "seat-powered-off", seat, AppTime.now()));
        }

        return updatedSeats;
    }

    private IotSeat requireSeat(Long seatId) {
        IotSeat seat = iotSeatService.getById(seatId);
        if (seat == null) {
            throw new IllegalArgumentException("Seat not found: " + seatId);
        }
        return seat;
    }

    private void updateSeatStateFields(IotSeat seat) {
        iotSeatService.update(new LambdaUpdateWrapper<IotSeat>()
                .eq(IotSeat::getId, seat.getId())
                .set(IotSeat::getPowerStatus, seat.getPowerStatus())
                .set(IotSeat::getSeatStatus, seat.getSeatStatus())
                .set(IotSeat::getCurrentUserId, seat.getCurrentUserId())
                .set(IotSeat::getCurrentSessionStartedAt, seat.getCurrentSessionStartedAt()));
    }

    private IotSeat requireSeat(SeatStateSyncItem item) {
        if (item == null) {
            throw new IllegalArgumentException("Seat item is missing");
        }
        if (item.getSeatId() != null) {
            return requireSeat(item.getSeatId());
        }
        String normalizedSeatCode = normalizeSeatCode(item.getSeatCode());
        if (normalizedSeatCode.isBlank()) {
            throw new IllegalArgumentException("Seat code is missing");
        }

        IotSeat seat = iotSeatService.getOne(new LambdaQueryWrapper<IotSeat>()
                .eq(IotSeat::getSeatCode, normalizedSeatCode)
                .last("LIMIT 1"), false);
        if (seat != null) {
            return seat;
        }

        seat = iotSeatService.list().stream()
                .filter(candidate -> normalizedSeatCode.equals(normalizeSeatCode(candidate.getSeatCode()))
                        || normalizedSeatCode.equals(normalizeSeatCode(candidate.getSeatName())))
                .findFirst()
                .orElse(null);
        if (seat == null) {
            throw new IllegalArgumentException("Seat not found: " + item.getSeatCode());
        }
        return seat;
    }

    private String defaultText(String text, String fallback) {
        return text == null || text.isBlank() ? fallback : text;
    }

    private String normalizeSeatCode(String value) {
        if (value == null) {
            return "";
        }
        String normalized = value.trim()
                .toLowerCase(Locale.ROOT)
                .replace("seat", "")
                .replace("-", "")
                .replace("_", "")
                .replace(" ", "");
        if (normalized.matches("\\d+")) {
            return String.format(Locale.ROOT, "%02d", Integer.parseInt(normalized));
        }
        return normalized;
    }

    private String resolveSeatLabel(IotSeat seat) {
        if (seat.getSeatCode() != null && !seat.getSeatCode().isBlank()) {
            return seat.getSeatCode();
        }
        if (seat.getSeatName() != null && !seat.getSeatName().isBlank()) {
            return seat.getSeatName();
        }
        return "Seat-" + seat.getId();
    }

    private IotUser resolveTemporaryUser() {
        IotUser tempUser = iotUserService.getOne(new LambdaQueryWrapper<IotUser>()
                .eq(IotUser::getUserCode, TEMP_USER_CODE)
                .last("LIMIT 1"), false);
        if (tempUser != null) {
            if (!TEMP_USER_NAME.equals(tempUser.getFullName())) {
                tempUser.setFullName(TEMP_USER_NAME);
                tempUser.setIdentityStatus("visitor");
                iotUserService.updateById(tempUser);
            }
            return tempUser;
        }

        tempUser = new IotUser();
        tempUser.setUserCode(TEMP_USER_CODE);
        tempUser.setFullName(TEMP_USER_NAME);
        tempUser.setIdentityStatus("visitor");
        tempUser.setRemark("system-generated temporary user");
        iotUserService.save(tempUser);
        return tempUser;
    }

    private IotUser resolveRequestedUser(SeatPowerRequest request) {
        if (request == null || request.getUserId() == null) {
            return null;
        }
        IotUser user = iotUserService.getById(request.getUserId());
        if (user == null) {
            throw new IllegalArgumentException("User not found: " + request.getUserId());
        }
        return user;
    }

    private IotUser resolveLatestAuthenticatedUser() {
        AuthEventDetailVO auth = iotAuthEventService.getLatestCurrentDetail();
        if (auth == null || auth.getUserId() == null || !"granted".equalsIgnoreCase(defaultText(auth.getAuthResult(), ""))) {
            return null;
        }
        return iotUserService.getById(auth.getUserId());
    }

    private IotUser resolveSeatUser(IotSeat seat) {
        if (seat.getCurrentUserId() == null) {
            return null;
        }
        return iotUserService.getById(seat.getCurrentUserId());
    }

    private void markAuthEventConsumed(SeatPowerRequest request, Long seatId, Long userId) {
        if (request == null || request.getAuthEventId() == null) {
            return;
        }

        IotAuthEvent event = iotAuthEventService.getById(request.getAuthEventId());
        if (event == null || event.getSeatId() != null) {
            return;
        }

        if (event.getUserId() != null && userId != null && !event.getUserId().equals(userId)) {
            return;
        }

        event.setSeatId(seatId);
        iotAuthEventService.updateById(event);
    }

    private void markLatestAuthEventConsumed(SeatPowerRequest request, Long seatId, Long userId) {
        if (request != null && request.getAuthEventId() != null) {
            return;
        }
        AuthEventDetailVO auth = iotAuthEventService.getLatestCurrentDetail();
        if (auth == null || auth.getAuthEventId() == null || auth.getUserId() == null || !auth.getUserId().equals(userId)) {
            return;
        }
        IotAuthEvent event = iotAuthEventService.getById(auth.getAuthEventId());
        if (event != null && event.getSeatId() == null) {
            event.setSeatId(seatId);
            iotAuthEventService.updateById(event);
        }
    }

    private IotSeatSession ensureActiveSession(IotSeat seat, Long userId, String source, LocalDateTime startedAt) {
        IotSeatSession activeSession = iotSeatSessionService.getActiveSessionBySeatId(seat.getId());
        if (activeSession != null) {
            activeSession.setUserId(userId);
            activeSession.setSessionSource(normalizeSessionSource(source));
            activeSession.setStartedAt(startedAt == null ? AppTime.now() : startedAt);
            activeSession.setDurationSeconds(0);
            activeSession.setBillingHours(0);
            activeSession.setChargeAmount(BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP));
            iotSeatSessionService.updateById(activeSession);
            return activeSession;
        }

        IotSeatSession session = new IotSeatSession();
        session.setSeatId(seat.getId());
        session.setUserId(userId);
        session.setSessionSource(normalizeSessionSource(source));
        session.setStartedAt(startedAt == null ? AppTime.now() : startedAt);
        session.setDurationSeconds(0);
        session.setBillingHours(0);
        session.setHourlyRate(defaultRate(seat.getHourlyRate()));
        session.setChargeAmount(BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP));
        session.setSessionStatus("active");
        iotSeatSessionService.save(session);
        return session;
    }

    private BigDecimal calculateChargeAmount(LocalDateTime startedAt, BigDecimal hourlyRate) {
        if (startedAt == null) {
            return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        }
        int durationSeconds = Math.max((int) Duration.between(startedAt, AppTime.now()).getSeconds(), 0);
        if (durationSeconds < 60) {
            return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        }
        int billingHours = Math.max(1, (int) Math.ceil(durationSeconds / 3600.0));
        BigDecimal amount = defaultRate(hourlyRate).multiply(BigDecimal.valueOf(billingHours)).setScale(2, RoundingMode.HALF_UP);
        return capChargeAmount(amount);
    }

    private IotSeatSession finishRecoveredSession(IotSeat seat, IotUser currentUser, String source) {
        LocalDateTime startedAt = seat.getCurrentSessionStartedAt() == null ? AppTime.now() : seat.getCurrentSessionStartedAt();
        LocalDateTime endedAt = AppTime.now();
        int durationSeconds = Math.max((int) Duration.between(startedAt, endedAt).getSeconds(), 0);
        int billingHours = durationSeconds < 60 ? 0 : Math.max(1, (int) Math.ceil(durationSeconds / 3600.0));
        BigDecimal hourlyRate = defaultRate(seat.getHourlyRate());
        BigDecimal chargeAmount = billingHours == 0
                ? BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP)
                : capChargeAmount(hourlyRate.multiply(BigDecimal.valueOf(billingHours)).setScale(2, RoundingMode.HALF_UP));

        IotSeatSession session = new IotSeatSession();
        session.setSeatId(seat.getId());
        session.setUserId(currentUser == null ? seat.getCurrentUserId() : currentUser.getId());
        session.setSessionSource(normalizeSessionSource(source));
        session.setStartedAt(startedAt);
        session.setEndedAt(endedAt);
        session.setDurationSeconds(durationSeconds);
        session.setBillingHours(billingHours);
        session.setHourlyRate(hourlyRate);
        session.setChargeAmount(chargeAmount);
        session.setSessionStatus("finished");
        iotSeatSessionService.save(session);
        return session;
    }

    private BigDecimal defaultRate(BigDecimal rate) {
        return rate == null ? BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP) : rate.setScale(2, RoundingMode.HALF_UP);
    }

    private BigDecimal capChargeAmount(BigDecimal amount) {
        BigDecimal normalized = defaultRate(amount);
        return normalized.compareTo(MAX_CHARGE_AMOUNT) > 0 ? MAX_CHARGE_AMOUNT : normalized;
    }

    private String normalizeSessionSource(String source) {
        String value = defaultText(source, "manual").trim().toLowerCase(Locale.ROOT);
        if (value.contains("rfid") || value.contains("auth")) {
            return "rfid_auth";
        }
        if (value.contains("restore") || value.contains("system")) {
            return "system_restore";
        }
        return "manual";
    }

    private String resolveUserName(IotUser user) {
        return user == null || user.getFullName() == null || user.getFullName().isBlank() ? "\u65e0\u4eba" : user.getFullName();
    }

    private String formatAmount(BigDecimal amount) {
        return defaultRate(amount).setScale(2, RoundingMode.HALF_UP).toPlainString();
    }
}

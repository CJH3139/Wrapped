package com.wrapped.sessions;

import com.wrapped.logs.LogEvent;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

public final class SessionBuilder {
    static final Duration RETRY_WINDOW = Duration.ofSeconds(60);
    static final Duration TRANSFER_WINDOW = Duration.ofSeconds(5);
    static final Duration ROLLOVER_MIN = Duration.ofHours(12);

    private record Transfer(Session.Target target, int port, LocalDateTime start, String account, LocalDateTime at) {
    }

    private final List<Session> out = new ArrayList<>();
    private LocalDate date;
    private LocalTime prev;
    private LocalDateTime now;
    private String account = "";
    private Session.Target openTarget;
    private LocalDateTime openStart;
    private String openAccount = "";
    private String worldPlayer = "";
    private int openPort;
    private Transfer transfer;
    private Session.Target retryTarget;
    private LocalDateTime retryAt;

    public SessionBuilder(LocalDate fileDate) {
        this.date = fileDate;
    }

    public static List<Session> build(LocalDate fileDate, List<LogEvent> events, Optional<LocalTime> lastTime) {
        SessionBuilder builder = new SessionBuilder(fileDate);
        for (LogEvent event : events) {
            builder.accept(event);
        }
        return builder.finish(lastTime);
    }

    public LocalDateTime now() {
        return now;
    }

    public Optional<Session.Target> open() {
        return Optional.ofNullable(openTarget);
    }

    public int openPort() {
        return openTarget == null ? 0 : openPort;
    }

    public void accept(LogEvent event) {
        LocalTime t = event.time();
        if (prev != null && t.isBefore(prev)) {
            if (rollsOver(prev, t)) {
                date = date.plusDays(1);
                prev = t;
            } else {
                t = prev;
            }
        } else {
            prev = t;
        }
        now = date.atTime(t);
        if (event instanceof LogEvent.Chat) {
            return;
        }
        Transfer pending = transfer;
        transfer = null;
        if (event instanceof LogEvent.Leave leave) {
            if (!leave.player().isEmpty() && openTarget != null && openTarget.kind() == Session.Kind.WORLD
                    && !leave.player().equals(worldPlayer)) {
                transfer = pending;
                return;
            }
            if (leave.transfer() && openTarget != null && openTarget.kind() == Session.Kind.SERVER) {
                transfer = new Transfer(openTarget, openPort, openStart, openAccount, now);
            }
            close(now);
        } else if (event instanceof LogEvent.GameStop stop) {
            close(now);
            retryTarget = null;
        } else if (event instanceof LogEvent.UserSet set) {
            close(now);
            retryTarget = null;
            account = set.name();
        } else if (event instanceof LogEvent.ServerConnect connect) {
            if (pending != null && account.equals(pending.account())
                    && Duration.between(pending.at(), now).compareTo(TRANSFER_WINDOW) <= 0) {
                resume(pending);
            } else {
                connect(Session.Target.server(HostNormalizer.normalize(connect.host())), connect.port());
            }
        } else if (event instanceof LogEvent.WorldJoin join) {
            close(now);
            retryTarget = null;
            openTarget = Session.Target.world();
            openStart = now;
            openAccount = account;
            worldPlayer = join.name();
        }
    }

    // log4j starts a new file at midnight, so a small step back is a clock change or two games sharing one log.
    static boolean rollsOver(LocalTime prev, LocalTime t) {
        return Duration.between(t, prev).compareTo(ROLLOVER_MIN) > 0;
    }

    private void resume(Transfer from) {
        if (!out.isEmpty()) {
            Session last = out.get(out.size() - 1);
            if (last.target().equals(from.target()) && last.start().equals(from.start())) {
                out.remove(out.size() - 1);
            }
        }
        openTarget = from.target();
        openPort = from.port();
        openStart = from.start();
        openAccount = from.account();
        retryTarget = from.target();
        retryAt = now;
    }

    private void connect(Session.Target target, int port) {
        boolean retry = target.equals(retryTarget) && retryAt != null
                && Duration.between(retryAt, now).compareTo(RETRY_WINDOW) <= 0;
        retryAt = now;
        if (retry && target.equals(openTarget)) {
            return;
        }
        if (retry && openTarget == null && openStart != null) {
            if (!out.isEmpty()) {
                Session last = out.get(out.size() - 1);
                if (last.target().equals(target) && last.start().equals(openStart)) {
                    out.remove(out.size() - 1);
                }
            }
            openTarget = target;
            openPort = port;
            openAccount = account;
            return;
        }
        close(now);
        retryTarget = target;
        openTarget = target;
        openPort = port;
        openStart = now;
        openAccount = account;
    }

    private void close(LocalDateTime end) {
        add(openAccount, openTarget, openStart, end, openPort);
        openTarget = null;
    }

    public LocalDateTime endAt(Optional<LocalTime> lastTime) {
        if (lastTime.isPresent()) {
            LocalTime last = lastTime.get();
            if (prev != null && last.isBefore(prev)) {
                return rollsOver(prev, last) ? date.plusDays(1).atTime(last) : date.atTime(prev);
            }
            return date.atTime(last);
        }
        return prev == null ? null : date.atTime(prev);
    }

    public List<Session> finish(Optional<LocalTime> lastTime) {
        if (openTarget != null) {
            add(openAccount, openTarget, openStart, endAt(lastTime), openPort);
        }
        return out;
    }

    private void add(String sessionAccount, Session.Target target, LocalDateTime start, LocalDateTime end, int port) {
        if (target == null) {
            return;
        }
        Session s = new Session(sessionAccount, target, start, end, false, target.kind() == Session.Kind.SERVER ? port : 0);
        if (!s.duration().isNegative() && !s.duration().isZero()) {
            out.add(s);
        }
    }
}

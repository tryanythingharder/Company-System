/*
 * 定时清理两张只增不减的表（PRODUCTION_READINESS 二节 P1-3）。
 *
 *  - idempotency_keys：响应过期超过 1 天的已完成记录；以及卡在 PENDING 超过 1 天的残留
 *    （事务回滚时 PENDING 行随事务撤销，正常不会残留，这里只是兜底）。
 *  - event_outbox：超过 EVENT_RETENTION_DAYS 的事件。删除前先把 event_clock.retained_from
 *    推进到被删的最大 id，让 SSE 窗口下界与实际数据一致，旧游标收到 resync_required。
 *
 * 分批删除（每批 BATCH 行、每轮最多 MAX_BATCHES 批），避免长事务与大范围行锁；
 * 每小时执行一次，单机部署不需要分布式锁。
 */
package com.pig4cloud.pig.mold.system;

import com.pig4cloud.pig.mold.event.EventStreamService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@EnableScheduling
@RequiredArgsConstructor
public class MoldHousekeeping {

	static final int BATCH = 1000;

	static final int MAX_BATCHES = 50;

	private final JdbcTemplate jdbcTemplate;

	@Scheduled(initialDelayString = "PT5M", fixedDelayString = "PT1H")
	public void run() {
		try {
			int keys = purgeIdempotencyKeys();
			int events = purgeEventOutbox();
			if (keys > 0 || events > 0) {
				log.info("定时清理完成 idempotency_keys={} event_outbox={}", keys, events);
			}
		}
		catch (RuntimeException ex) {
			log.warn("定时清理失败，下个周期重试", ex);
		}
	}

	int purgeIdempotencyKeys() {
		int total = 0;
		for (int i = 0; i < MAX_BATCHES; i++) {
			int n = jdbcTemplate.update("""
					DELETE FROM idempotency_keys
					WHERE (state = 'COMPLETED' AND response_expires_at < DATE_SUB(UTC_TIMESTAMP(3), INTERVAL 1 DAY))
					   OR (state = 'PENDING' AND created_at < DATE_SUB(UTC_TIMESTAMP(3), INTERVAL 1 DAY))
					LIMIT ?
					""", BATCH);
			total += n;
			if (n < BATCH) {
				break;
			}
		}
		return total;
	}

	int purgeEventOutbox() {
		Long maxAged = jdbcTemplate.queryForObject(
				"SELECT COALESCE(MAX(id), 0) FROM event_outbox WHERE created_at < DATE_SUB(UTC_TIMESTAMP(3), INTERVAL ? DAY)",
				Long.class, EventStreamService.EVENT_RETENTION_DAYS);
		if (maxAged == null || maxAged <= 0) {
			return 0;
		}
		jdbcTemplate.update("UPDATE event_clock SET retained_from = GREATEST(retained_from, ?) WHERE singleton = 1",
				maxAged);
		int total = 0;
		for (int i = 0; i < MAX_BATCHES; i++) {
			int n = jdbcTemplate.update("DELETE FROM event_outbox WHERE id <= ? ORDER BY id LIMIT ?", maxAged, BATCH);
			total += n;
			if (n < BATCH) {
				break;
			}
		}
		return total;
	}

}

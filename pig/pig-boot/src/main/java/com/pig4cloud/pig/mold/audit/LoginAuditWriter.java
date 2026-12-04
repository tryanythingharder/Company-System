/*
 * 登录审计（PRODUCTION_READINESS 二节 P1-5）。
 *
 * 与 AuditWriter 不同：登录不在业务事务里，且审计写失败绝不能影响登录结果，
 * 所以这里自己写一行、吞掉异常只记日志。entity_type 固定 AUTH，entity_id 为登录名（小写、截断 64），
 * actor_id 只有成功时才填（失败时账号可能不存在，外键不允许乱填）。
 */
package com.pig4cloud.pig.mold.audit;

import com.pig4cloud.pig.mold.web.MoldRequestIdFilter;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.Locale;

@Slf4j
@Component
@RequiredArgsConstructor
public class LoginAuditWriter {

	public static final String ENTITY_TYPE = "AUTH";

	public static final String LOGIN_SUCCESS = "LOGIN_SUCCESS";

	public static final String LOGIN_FAILED = "LOGIN_FAILED";

	public static final String LOGIN_LOCKED = "LOGIN_LOCKED";

	public static final String LOGIN_BLOCKED = "LOGIN_BLOCKED";

	private final JdbcTemplate jdbcTemplate;

	public void record(String loginName, String action, String actorId, String ip) {
		try {
			String entityId = normalize(loginName);
			HttpServletRequest request = currentRequest();
			String requestId = request == null ? null : (String) request.getAttribute(MoldRequestIdFilter.ATTRIBUTE);
			String userAgent = request == null ? null : request.getHeader("User-Agent");
			jdbcTemplate.update("""
					INSERT INTO audit_logs (entity_type, entity_id, action, actor_id, request_id, ip, user_agent)
					VALUES (?, ?, ?, ?, ?, ?, ?)
					""", ENTITY_TYPE, entityId, action, actorId, requestId, truncate(ip, 45), userAgent);
		}
		catch (RuntimeException ex) {
			log.warn("登录审计写入失败 action={}", action, ex);
		}
	}

	static String normalize(String loginName) {
		if (loginName == null || loginName.isBlank()) {
			return "-";
		}
		return truncate(loginName.trim().toLowerCase(Locale.ROOT), 64);
	}

	private static String truncate(String value, int max) {
		if (value == null) {
			return null;
		}
		return value.length() <= max ? value : value.substring(0, max);
	}

	private HttpServletRequest currentRequest() {
		if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes) {
			return attributes.getRequest();
		}
		return null;
	}

}

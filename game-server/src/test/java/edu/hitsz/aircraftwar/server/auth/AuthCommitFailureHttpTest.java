package edu.hitsz.aircraftwar.server.auth;

import com.fasterxml.jackson.databind.JsonNode;
import java.sql.Connection;
import java.sql.Statement;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.sql.DataSource;
import org.apache.ibatis.executor.Executor;
import org.apache.ibatis.mapping.MappedStatement;
import org.apache.ibatis.plugin.Interceptor;
import org.apache.ibatis.plugin.Intercepts;
import org.apache.ibatis.plugin.Invocation;
import org.apache.ibatis.plugin.Signature;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import static org.assertj.core.api.Assertions.assertThat;

@Import(AuthCommitFailureHttpTest.CommitFailureConfiguration.class)
class AuthCommitFailureHttpTest extends AuthHttpTestSupport {

    @Autowired
    private KillBeforeCommit fault;

    @Test
    void physicalConnectionKilledBeforeCommitReturns503AndRollsBackRotation() throws Exception {
        register("commit_pilot");
        JsonNode original = login("commit_pilot");
        fault.armed.set(true);

        error(refresh(value(original, "refreshToken")), 503, "AUTH_SERVICE_UNAVAILABLE");

        assertThat(fault.fired.get()).isTrue();
        assertThat(count("auth_refresh_token")).isOne();
        assertThat(jdbc.queryForObject("SELECT used_at IS NULL FROM auth_refresh_token", Boolean.class)).isTrue();
        assertThat(me(value(original, "accessToken")).statusCode()).isEqualTo(200);
        assertThat(refresh(value(original, "refreshToken")).statusCode()).isEqualTo(200);
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class CommitFailureConfiguration {
        @Bean
        KillBeforeCommit killBeforeCommit(DataSource dataSource) {
            return new KillBeforeCommit(dataSource);
        }
    }

    /** 测试专用 MyBatis 插件：实际写入后，在真实提交前通过另一个连接杀掉当前 MySQL 连接。 */
    @Intercepts(@Signature(type = Executor.class, method = "update", args = {MappedStatement.class, Object.class}))
    static class KillBeforeCommit implements Interceptor {
        private final DataSource dataSource;
        private final AtomicBoolean armed = new AtomicBoolean();
        private final AtomicBoolean fired = new AtomicBoolean();

        KillBeforeCommit(DataSource dataSource) {
            this.dataSource = dataSource;
        }

        @Override
        public Object intercept(Invocation invocation) throws Throwable {
            Object result = invocation.proceed();
            MappedStatement statement = (MappedStatement) invocation.getArgs()[0];
            if (statement.getId().equals(AuthMapper.class.getName() + ".rotateAccess") && armed.compareAndSet(true, false)) {
                TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                    @Override
                    public void beforeCommit(boolean readOnly) {
                        Connection current = DataSourceUtils.getConnection(dataSource);
                        try (Statement query = current.createStatement(); var rows = query.executeQuery("SELECT CONNECTION_ID()")) {
                            rows.next();
                            long connectionId = rows.getLong(1);
                            try (Connection independent = dataSource.getConnection(); Statement kill = independent.createStatement()) {
                                kill.execute("KILL CONNECTION " + connectionId);
                                fired.set(true);
                            }
                        } catch (java.sql.SQLException failure) {
                            throw new IllegalStateException("测试连接故障注入失败");
                        }
                    }
                });
            }
            return result;
        }

        @Override
        public void setProperties(Properties properties) {
        }
    }
}

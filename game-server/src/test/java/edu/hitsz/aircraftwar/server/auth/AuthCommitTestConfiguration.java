package edu.hitsz.aircraftwar.server.auth;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.apache.ibatis.executor.Executor;
import org.apache.ibatis.mapping.MappedStatement;
import org.apache.ibatis.plugin.Interceptor;
import org.apache.ibatis.plugin.Intercepts;
import org.apache.ibatis.plugin.Invocation;
import org.apache.ibatis.plugin.Signature;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import static org.assertj.core.api.Assertions.assertThat;

@TestConfiguration(proxyBeanMethods = false)
public class AuthCommitTestConfiguration {
    @Bean
    CommitGate commitGate(javax.sql.DataSource dataSource) {
        return new CommitGate(dataSource);
    }

    public static final class Gate {
        final CountDownLatch entered = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        public void open() { release.countDown(); }
        public void pause() {
            entered.countDown();
            try { assertThat(release.await(10, TimeUnit.SECONDS)).as("release controlled gate").isTrue(); }
            catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); throw new AssertionError(interrupted); }
        }
        public void awaitEntered() throws Exception { assertThat(entered.await(5, TimeUnit.SECONDS)).as("enter controlled gate").isTrue(); }
    }
    @Intercepts(@Signature(type = Executor.class, method = "update", args = {MappedStatement.class, Object.class}))
    public static class CommitGate implements Interceptor {
        private final java.util.concurrent.atomic.AtomicReference<Gate> next = new java.util.concurrent.atomic.AtomicReference<>();
        private final javax.sql.DataSource dataSource;
        private volatile String statement = "revoke";
        volatile boolean killConnection;
        volatile boolean killed;
        volatile boolean rollback;
        CommitGate(javax.sql.DataSource dataSource) { this.dataSource = dataSource; }
        public Gate arm() { return arm("revoke"); }
        public Gate arm(String statement) {
            this.statement = statement; killConnection = false; killed = false; rollback = false;
            Gate gate = new Gate(); next.set(gate); return gate;
        }
        public void forceRollback() { rollback = true; }
        void beforeCommit(Gate gate) {
            gate.pause();
            if (rollback) throw new IllegalStateException("controlled transaction rollback");
            if (killConnection) {
                var current = org.springframework.jdbc.datasource.DataSourceUtils.getConnection(dataSource);
                try (var query = current.createStatement(); var rows = query.executeQuery("SELECT CONNECTION_ID()")) {
                    rows.next();
                    try (var independent = dataSource.getConnection(); var kill = independent.createStatement()) {
                        kill.execute("KILL CONNECTION " + rows.getLong(1));
                        killed = true;
                    }
                } catch (java.sql.SQLException failure) { throw new IllegalStateException("test fault failed", failure); }
            }
        }
        @Override public Object intercept(Invocation invocation) throws Throwable {
            Object result = invocation.proceed();
            if (((MappedStatement) invocation.getArgs()[0]).getId().equals(AuthMapper.class.getName() + "." + statement)) {
                Gate gate = next.getAndSet(null);
                if (gate != null) TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                    @Override public void beforeCommit(boolean readOnly) { CommitGate.this.beforeCommit(gate); }
                });
            }
            return result;
        }
    }
}

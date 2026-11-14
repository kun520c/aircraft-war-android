package edu.hitsz.aircraftwar.server.support;

import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;

@SpringBootTest
@AutoConfigureMockMvc
@Import(MySqlTestConfiguration.class)
@TestPropertySource(properties = {
        // 即使开发环境配置了业务库，也由测试属性及 ServiceConnection 覆盖。
        "ACCOUNT_DB_URL=jdbc:mysql://127.0.0.1:1/must_not_be_used",
        "ACCOUNT_DB_USERNAME=unused",
        "ACCOUNT_DB_PASSWORD=unused",
        "ACCOUNT_DB_MIGRATION_USERNAME=unused",
        "ACCOUNT_DB_MIGRATION_PASSWORD=unused"
})
public abstract class MySqlIntegrationTest {
}

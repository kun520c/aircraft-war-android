package edu.hitsz.aircraft;

import edu.hitsz.bullet.BaseBullet;
import edu.hitsz.strategy.CircleShootStrategy;
import edu.hitsz.strategy.ScatterShootStrategy;
import edu.hitsz.strategy.StraightShootStrategy;
import org.junit.jupiter.api.*;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class HeroAircraftTest {

    private HeroAircraft hero;

    @BeforeEach
    void setUp() {
        hero = HeroAircraft.getInstance();
        hero.resetForGame(1000);
    }

    // ==================== decreaseHp 测试 ====================

    @Test
    @Order(1)
    @DisplayName("decreaseHp: 正常扣血")
    void decreaseHp_Normal() {
        int beforeHp = hero.getHp();
        hero.decreaseHp(30);
        assertEquals(beforeHp - 30, hero.getHp());
        assertTrue(!hero.notValid());
    }

    @Test
    @Order(2)
    @DisplayName("decreaseHp: 扣血至恰好为0")
    void decreaseHp_ToZero() {
        hero.decreaseHp(1000);
        assertEquals(0, hero.getHp());
        assertTrue(hero.notValid());
    }

    @Test
    @Order(3)
    @DisplayName("decreaseHp: 过量伤害不产生负HP")
    void decreaseHp_Overkill() {
        hero.decreaseHp(2000);
        assertEquals(0, hero.getHp());
        assertTrue(hero.notValid());
    }

    // ==================== increaseHp 测试 ====================

    @Test
    @Order(4)
    @DisplayName("increaseHp: 正常回血")
    void increaseHp_Normal() {
        hero.decreaseHp(50);
        int beforeHp = hero.getHp();
        hero.increaseHp(30);
        assertEquals(beforeHp + 30, hero.getHp());
    }

    @Test
    @Order(5)
    @DisplayName("increaseHp: 回血不超过最大HP")
    void increaseHp_OverhealCapped() {
        hero.decreaseHp(10);
        hero.increaseHp(50);
        assertEquals(1000, hero.getHp());
    }

    @Test
    @Order(6)
    @DisplayName("increaseHp: 满血时回血不变")
    void increaseHp_AtMaxHP() {
        assertEquals(1000, hero.getHp());
        hero.increaseHp(30);
        assertEquals(1000, hero.getHp());
    }

    // ==================== shoot 测试 ====================

    @Test
    @Order(7)
    @DisplayName("shoot: 默认直射策略发射1发子弹")
    void shoot_DefaultStrategy() {
        List<BaseBullet> bullets = hero.shoot();
        assertEquals(1, bullets.size());
    }

    @Test
    @Order(8)
    @DisplayName("shoot: 散射策略发射3发子弹")
    void shoot_ScatterStrategy() {
        hero.setShootStrategy(new ScatterShootStrategy(true));
        List<BaseBullet> bullets = hero.shoot();
        assertEquals(3, bullets.size());
    }

    @Test
    @Order(9)
    @DisplayName("shoot: 环射策略发射20发子弹")
    void shoot_CircleStrategy() {
        hero.setShootStrategy(new CircleShootStrategy(true));
        List<BaseBullet> bullets = hero.shoot();
        assertEquals(20, bullets.size());
    }

    @Test
    @Order(10)
    @DisplayName("shoot: 策略切换后恢复直射")
    void shoot_StrategySwitchBack() {
        hero.setShootStrategy(new CircleShootStrategy(true));
        hero.shoot();
        hero.setShootStrategy(new StraightShootStrategy(true));
        List<BaseBullet> bullets = hero.shoot();
        assertEquals(1, bullets.size());
    }

    // ==================== 单例测试 ====================

    @Test
    @Order(0)
    @DisplayName("getInstance: 单例模式返回同一实例")
    void getInstance_SameInstance() {
        HeroAircraft h1 = HeroAircraft.getInstance();
        HeroAircraft h2 = HeroAircraft.getInstance();
        assertSame(h1, h2);
    }
}

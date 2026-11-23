# 桌面迁移基线取证

维护迁移基线时，可用本工具重跑桌面原始测试和几何特征测试。准备 JDK 与独立 JUnit Console JAR 后，按下列步骤从仓库根目录执行。 [对应测试 · LegacyGeometryTest](src/edu/hitsz/migration/LegacyGeometryTest.java)

脚本适用于 macOS 和 Linux，需要 Bash、JDK 21 和 Maven Central 的 `org.junit.platform:junit-platform-console-standalone:1.11.4`。将 JAR 放在仓库外。从仓库根目录执行，路径可含空格和中文。

```sh
export JUNIT_JAR=/absolute/path/to/junit-platform-console-standalone-1.11.4.jar
./tools/migration-baseline/run.sh legacy
./tools/migration-baseline/run.sh geometry
```

不传参数或传 `all` 会运行两组。脚本沿用 [开发指南](../../docs/开发环境与运行指南.md#桌面回归测试) 的 `javac --release 11` 和 headless JUnit Console 流程，分别编译和选择旧测试、新测试，使用独立 JVM，启用 `--fail-if-no-tests`。任何一组失败都会导致非零退出。如需用 `tee` 保存控制台日志，请在 Bash 或 Zsh 中先启用 `set -o pipefail`。

脚本打印独立临时运行目录及 `reports/legacy`、`reports/geometry` 的位置，供查看 JUnit XML。临时目录提供旧代码期望的 `src/images/` 和 `src/videos/`，JUnit 临时文件也位于其中。排查完成后可删除脚本打印的临时目录。

尺寸测试以固定清单核对实际图片和 `ImageManager`。碰撞、位置及移动测试直接调用旧实体方法。两个人工飞机只设置宽高，碰撞仍由 `AbstractFlyingObject.crash` 执行。输入和期望值的含义、取证提交与更新规则见 [M00A 基线报告](../../docs/core-migration/M00A_桌面版行为基线与特征测试.md)。

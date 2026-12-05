# tests/

## 这个目录是干嘛的

词典核心逻辑的 JVM 单元测试区：远端词典客户端、结果缓存、调度器、MDX 读取器四个测试类，`vectors/` 放测试向量数据。

## 本层底线

- 测试只验证 [`app/`](../app/) 的核心逻辑，不碰用户数据与密钥；改实现先让对应测试跑红再改，改完回归全套（口径见根 [`AGENTS.md`](../AGENTS.md)）。
- 历史基线与已验证口径查 [`docs/verification-history.md`](../docs/verification-history.md)，不凭记忆报结果。

## 按需索引

- `DictionaryRemoteClientTest.java`、`DictionaryResultCacheTest.java`、`DictionarySchedulerTest.java`、`MdictReaderTest.java` — 四个测试类
- `vectors/` — 测试向量
- 配套运行脚本在根 [`scripts/`](../scripts/)（`test-*.sh`）

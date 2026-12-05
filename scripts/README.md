# scripts/

## 这个目录是干嘛的

本地与 CI 共用的校验脚本区：构建版本号分配一个，其余是针对具体功能的 shell 回归校验（悬浮气泡、悬浮搜索、MDX、OCR 手势、抽屉动效）。

## 本层底线

- 校验脚本只验证、不改业务代码；跑红先定位根因，不改脚本迁就失败（审查口径见根 [`AGENTS.md`](../AGENTS.md)）。
- 版本号只经 `allocate-build-version.py` 分配，不手改根目录 `version.properties` 抢号；构建与发布流程见根 README 分流表指向的 release skill。

## 按需索引

- `allocate-build-version.py` — 构建版本号分配
- `test-mdict.sh`、`test-ocr-gesture-rules.sh`、`test-floating-bubble-config.sh`、`test-floating-search-state.sh`、`test-drawer-motion.sh` — 按功能命名的回归校验，对应单元测试在根 [`tests/`](../tests/)

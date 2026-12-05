# docs/

## 这个目录是干嘛的

本仓的设计、实现与验证文档区：长期有效的设计与实现说明各一份，其余是按日期留档的历史验证记录，只查不改。

## 本层底线

- 改口径先改长期文档（`engineering-guidelines.md` / `implementation-reference.md`），历史验证记录是当时事实，不回改。
- 界面专项细则在本目录 `style/` 子目录，入口是根目录 [`style.md`](../style.md)，不在本目录另立一套。

## 按需索引

- 架构设计、35 MiB 源码 / 30 MiB APK 预算：[`engineering-guidelines.md`](engineering-guidelines.md)
- 当前功能与实现细节（OCR / MDX / 词库导入 / 缓存）：[`implementation-reference.md`](implementation-reference.md)
- 界面专项（抽屉、词库弹窗、加载气泡、动效、OCR 手势等）：`style/` 子目录各份
- 历史验证记录：[`verification-history.md`](verification-history.md) 为总索引，其余 `*-validation.md` 按日期与主题查
- 发布记录：[`release-notes.md`](release-notes.md)

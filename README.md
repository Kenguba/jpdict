# jpdict

原生 Android Java 应用，提供中文、英文、日文离线 OCR、MDX/MDD 词典、悬浮查词和 Groq 多语种查询。

## 按任务分流（仅按需读取命中项）

| 需要了解 / 正在处理 | 按需入口 | 说明与边界 |
| --- | --- | --- |
| **长期开发原则、增量上限 / 两轮熔断、权限** | [`规范/仓库规矩.md`](规范/仓库规矩.md) | 原根 AGENTS 全文（编码执行细则）；Agent 协作见根 [`AGENTS.md`](AGENTS.md) 指针 |
| **架构设计、35 MiB 源码 / 30 MiB APK 预算** | [`docs/engineering-guidelines.md`](docs/engineering-guidelines.md) | 原生 Java 等价分层与体积硬约束 |
| **当前功能、OCR / MDX / 词库导入 / 缓存** | [`docs/implementation-reference.md`](docs/implementation-reference.md) | 实现细节与兼容行为（按模块查段落，不全文读） |
| **界面视觉、颜色、手势与交互** | [`style.md`](style.md) | 改 UI 时必读；专项功能继续按需进 `docs/style/` |
| **历史测试与已验证记录** | [`docs/verification-history.md`](docs/verification-history.md) | 仅查历史基线或回归口径时按需读取 |
| **对抗式开发审查** | [`DEVELOPMENT_ADVERSARIAL_REVIEW.md`](DEVELOPMENT_ADVERSARIAL_REVIEW.md) | **仅当用户当次明确要求“对抗式审查”等时启用** |
| **构建、版本、ABI、签名与 Release** | [`.agents/skills/jpdict-release/SKILL.md`](.agents/skills/jpdict-release/SKILL.md) | **仅明确构建或发布任务时启用** |
| **Codex 指令与配置审计（只读）** | [`.agents/skills/jpdict-instruction-audit/SKILL.md`](.agents/skills/jpdict-instruction-audit/SKILL.md) | **仅明确要求审计指令或配置时启用** |

## 目录分层（下级 README）

| 目录 | 说明与入口 |
| --- | --- |
| 应用模块（源码与资源） | [`app/README.md`](app/README.md) |
| 设计、实现与验证文档 | [`docs/README.md`](docs/README.md) |
| 本地与 CI 校验脚本 | [`scripts/README.md`](scripts/README.md) |
| 核心逻辑单元测试 | [`tests/README.md`](tests/README.md) |
| 签名证书（只存公开证书，不存私钥） | [`signing/README.md`](signing/README.md) |

## 本仓不可违背的硬红线

1. **原生 Android Java**：不引入 Flutter Runtime 或形式化无收益抽象；具体代码克制与 Bug 审批（先只读定位根因、修 bug 净增 ≤100 B 硬上限／一般修改原则上 ≤500 B、两轮熔断）见 [`规范/仓库规矩.md`](规范/仓库规矩.md)。
2. **体积上限**：Git 跟踪自有文件总量 **≤ 35 MiB**（`35 × 1024 × 1024 B`）；每个正式发布 APK **≤ 30 MiB**（`30 × 1024 × 1024 B`）。
3. **自动发布高危警告**：[构建工作流](.github/workflows/build-jpdict.yml)在**每次推送 `main` 时触发**，签名 Secrets 满足后会直接发布正式 Release（阶段默认 `R`）。普通提交或改文档绝不擅自 `git push`；当前版本记录在 [version.properties](version.properties)。
4. **数据与离线兼容优先**：保留词典文件、SAF 授权、原子导入备份、离线 OCR、悬浮状态与版本签名兼容，不得损坏用户数据或泄漏密钥。
5. **网盘根目录**：只放既定顶层、禁散放；备份/旧版/交付包/中间产物入 `#备份/旧版归档/<项目_日期>/`，生成者收尾回读归位

共同变量与复用
- 同一参数在两处以上使用，先立单点定义（常量或规格对象）再引用，禁止各处写死同一数值
- 同一数值或同一含义的值在代码中出现两次以上，一律用同一个变量名引用，禁止重复写字面量
- 创建变量须合理：命名表意、作用域默认最小，仅多处引用或确需全局共享时才用全局作用域；生命周期与持有关系清楚，禁止无谓的长生命周期持有与引用外泄，严防内存泄露；常量按常量写法定义，不写成普通变量
- 相同逻辑在两处以上出现，抽为共用函数或组件复用，禁止复制实现
- 界面规格常量（尺寸、比例、时长、色值、透明度等用户不可调规格）集中一处管理；用户可调参数走配置层，两层分开，常量不散进界面代码
- 改一处规格值须全仓同值同步变更，禁止新旧值并存

**间距规范（通用）**：间距分元素间距（盒子的 padding、margin、gap 数值）与视觉间距（眼睛看到的空隙，按可见边缘量：文字以字形底沿、滑块以轨道下沿、长条以长条下沿为准）；规范管视觉间距，元素自带内边距或行高留白时元素间距相应扣减使视觉间距对齐档位；间距只许用固定档位 4、8、12、16、24、32，按档位命名 space-4、space-8、space-12、space-16、space-24、space-32，代码一律引用名字不散写裸数字；触控目标最小 48、常用条高 56 属尺寸档不算间距；确需档位外数值属特殊间距，单独命名加 x- 前缀（如 x-space-20）并在定义处注明理由，未加 x- 的档位外数值一律违规；出处：jpcard 仓 eg/pages/ui-design-rules 的固定设计变量档位

**设计模式（接口·依赖倒置·策略·插件化）**：架构先行——动手前以顶级架构师的标准把结构想清再落代码；能用设计模式的地方优先用，不把逻辑和参数一股脑写死。核心代码只依赖接口、不依赖具体实现（依赖倒置）；同类行为做成可替换的策略，换实现不改调用方（策略模式）；参数走配置层与单点定义，不散写死值；可独立增删的功能一律插件化：本体单独成组、核心只留接口与注册一处、自带开关——关开关即回到无此功能时的行为（软脱），删本体与注册一处即彻底移除、核心零改动（硬脱）。确无替换、增删或多实现可能的一次性简单逻辑不强套，避免过度设计

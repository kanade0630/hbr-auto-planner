# Phase 2 编译数据缺陷评估与修复建议

> 记录日期：2026-12-25（已根据代码与数据复核结果更新）  
> 数据基线：`data/compiled/*.json`（版本 `6.14.0`，对照 `data/raw/*.json` 核验）  
> 相关代码提交：`6f4806b`（Phase 2）、`9fb37d6`（Phase 3）  
> 调研依据：[p3-golden-scenarios.md](./.codex-tasks/p3-golden-scenarios.md)

## 1. 概述与核心结论

在 Phase 3 前置数据完备性核验及后续代码复核中，对 `data/compiled/*.json` 全量产物、`data/raw/*.json` 原始表及 `hbr-data-pipeline` / `hbr-simulator` 源码进行了交叉审计。结果显示：

- **不是“遗漏执行编译”**：`data/compiled/*.json`（共 17 个 JSON 文件）已由 `hbr-data-pipeline` 完整编译生成，并通过了 `CompiledMasterDataGateTest` 的 `0 unmapped skill_type` / `0 unknown DSL symbol` 门禁。
- **问题本质**：属于 **`hbr-data-pipeline` 归一化逻辑未完全消化上游数据结构差异（含 `passives.json` 重复 ID 与浮点 ID 截断）**，以及 **`data/overrides/skill-part-order.json` 尚未配置且 CLI 默认未启用覆写目录**。修复相关代码或配置后，仍需重新执行一次编译以刷新 `data/compiled/` 产物。
- **当前阻塞性**：不阻塞已交付的 Phase 3（黄金轴当前为空被动运行并已绕开 `TTojoSkill08`），但 **D1 将直接阻塞 Phase 4 后端自动装配与 Phase 5 风格被动展示**，建议在 Phase 4 开工前优先解决 D1 与 D2。

---

## 2. 缺陷总览

| 编号 | 缺陷名称 | 严重度 | 根因类型 | Phase 3（现状） | Phase 4（求解器 / 后端 API） | Phase 5（薄前端） | 建议处理时机 |
|---|---|---|---|---|---|---|---|
| **D1** | `CompiledStyle.passiveIds` 与 `passives.json` 0/1309 失配，且 `passives.json` 自身含 45 组重复 ID（48 条冲突项） | 严重 | 未对齐两套 ID 体系 + `raw/passives.json` 采用 `styleId * 100 + lb` 且含 `.5` 浮点 ID 被截断 | 无直接影响（全部 6 个黄金轴 JSON 的 `passiveIds` 均为 `[]`，零被动运行） | **直接失真**：按风格自动装配 `PartyMember` 会丢失全部风格被动；若不先消除重复 ID 仍会静默覆盖 48 条 | 风格卡片被动列表为空或缺失冲突被动 | **Phase 4 前必修** |
| **D2** | 缺失全风格通用被动 `Passive.Overdrive_DamageUp` | 严重 | 编译管道仅读 `raw/passives.json`，未补采 `raw/styles.json` 内嵌被动 | 内部自洽（黄金轴为 `hbr-core` 独立推导值） | OD 增伤已由独立 `odMul` 乘区结算，补录时须在模拟器侧显式 no-op 以防误叠为常驻 +10% `AttackUp` | 被动展示缺失通用 OD+10% 被动 | **与 D1 一并修复** |
| **D3** | `TTojoSkill08` 等 `hits.id=99, type="Main"` 降防落入 `postEffects` | 高 | 上游标注歧义 + `data/overrides/` 为空且 CLI 默认未启用 `--overrides-dir` | 已绕开（改选 `TTojoSkill04` / `MAikawaSkill54`） | 先降防后攻击技能漏吃自身降防，单发伤害与求解评估偏低 | 逐回合乘区拆解漏显自身降防 | 按实测逐项补覆写 |

---

## 3. 分项详析

### 3.1 D1：`CompiledStyle.passiveIds` 与 `passives.json.id` 100% 失配（及 `passives.json` 重复 ID）

#### 现象与实测数据
- `compiled/styles.json` 中 388 个风格共引用 `1,309` 条 `passiveIds`（上游 `57xxxxxx` ID 体系）。
- `raw/passives.json` 的真实 ID 编码规则为 **`styleId * 100 + lb`**（并非 `styleId * 100 + idx`），且包含 **3 条 `.5` 浮点 ID**（`100210800.5`、`100220800.5`、`100660700.5`），在归一化时被 `EntityNormalizer.java`（L106）整数解析截断。
- 结果 `compiled/passives.json` 共 `921` 条记录，但唯一 `id` 仅 **`873`** 个，存在 **`45` 组 ID 冲突（涉及 `93` 条记录，`48` 条冲突项）**（例如 `100111200` 同时对应 `RKayamori12` 的两条 LB0 被动）。
- 正向关联：`styles.passiveIds` → `passives.json.id` 命中率为 **`0 / 1309`**。
- 反向关联：`passives.json` 中 **`921 / 921`** 条记录均可通过 `id / 100 == style.id` 归属到对应风格；`raw/styles.json` 中 `limit_break.bonus_per_level` 的 0-indexed `step` 与 `compiled/passives.json` 的 `requiredLimitBreak`（来自 `raw/passives.json` 的 `lb`）为 `712 / 712` 一致。
- **不可直接改用 `57xxxxxx` 作为 `CompiledPassive.id`**：尽管 `57xxxxxx` 与 `label` 严格一一对应，但实测有 **31** 种被动 `label` 在不同风格上对应不同的 `requiredLimitBreak`（如 `Passive.Turn_HealSp01` 在不同风格上分别为 LB0 或 LB1），单条 `CompiledPassive` 无法同时承载多个 `requiredLimitBreak`。

#### 代码根因定位
- `backend/hbr-data-pipeline/src/main/java/com/hbr/planner/pipeline/normalize/EntityNormalizer.java`（L106、L229–L246、L266）：
  - `passive(...)` 直接使用 `JsonSupport.integer(raw, "id", 0)`（内部 `asInt()`），导致 3 条 `.5` 浮点 ID 被截断，且未消除同风格同 `lb` 多被动导致的重复 ID；
  - `styles(...)` 方法直接读取原始 `style.passives[].id` 与 `limit_break.bonus_per_level[].bonus[].id`（即 `57xxxxxx`），并用 `LinkedHashSet<Integer>` 去重，未与已编译的 `passives` 列表进行 ID 映射对齐。
- `backend/hbr-data-pipeline/src/main/java/com/hbr/planner/pipeline/compile/MasterDataCompiler.java`（L53–L58）：
  - 调用 `entities.styles(JsonSupport.read(rawDir.resolve("styles.json")), latents)` 时未传入 `passives` 列表，导致 `EntityNormalizer.styles` 无法建立关联索引。
- 下游 `Map<Integer, CompiledPassive>`（如 `GoldenRotationLoader.java`）会静默覆盖重复 `id`，丢弃全部 48 条冲突被动。

#### 分阶段影响面
- **Phase 3（现状）**：不受当前构建阻塞，但**实际并未覆盖被动查表路径**。实测 `data/golden-rotations/` 下全部 6 个 JSON 文件（`01-normal-od3.json` ～ `05b-element-shield-hp-bars.json`）中，所有成员的 `passiveIds` 均为 `[]`（合计 `0` 条），目前黄金轴为零被动运行。
- **Phase 4（`hbr-server` / `hbr-solver`）**：**严重阻塞**。当 `/api/v1/calc/stats`、`/api/v1/simulate`、`/api/v1/solve` 按用户选择的 `styleId` + `limitBreak` 自动装配 `PartyMember` 时，若按 `style.passiveIds()` 查找被动，会 **100% 查空**；即便仅将 `passiveIds` 映射到现有 `CompiledPassive.id`，仍会因 45 组重复 ID 静默丢失 48 条风格被动。
- **Phase 5（前端）**：风格卡片无法正确展示自带被动与突破解锁被动。

#### 具体修复建议与验收门禁
1. **先保证 `CompiledPassive.id` 全局唯一（不改 IR 模型）**：在 `EntityNormalizer.passives(...)` 中按 `(styleId, lb, label)` 确定性排序，为每条风格被动生成真正唯一的整数 ID（例如 `styleId * 100 + seq` 或 `styleId * 1000 + seq`，单风格被动数远小于 100），彻底消除 45 组 ID 冲突与 `.5` 浮点截断。
2. 调整 `MasterDataCompiler.java` 与 `EntityNormalizer.styles(...)` 签名，传入已编译的 `List<CompiledPassive> passives`（全仓仅 `MasterDataCompiler` 1 处调用）。
3. 在 `EntityNormalizer.styles(...)` 中按 `(styleId, label)` 将 `CompiledStyle.passiveIds` 映射到上述唯一 ID，并保留 `limit_break` 解锁被动的 `requiredLimitBreak` 语义；公共被动（如 D2 中的 `Passive.Overdrive_DamageUp`）按 `label` 关联到独立 ID（如 `57000002`）。
4. 在 `CompiledMasterDataGateTest.java` 增加强制双门禁断言：
   - `passives` 的唯一 `id` 集合大小必须等于 `passives.size()`（**0 重复**）；
   - 全部 `CompiledStyle.passiveIds` 必须 **`100%` 命中** `passives` 的 `id` 索引（补齐 D2 后应达到 `0` 失配）。
5. 重新编译刷新 `data/compiled/passives.json`、`styles.json` 与 `manifest.json`。

---

### 3.2 D2：缺失全风格通用被动 `Passive.Overdrive_DamageUp`

#### 现象与实测数据
- `raw/styles.json` 中 `passives[]` 含 `158` 种 `label`、`limit_break` 含 `266` 种 `label`，合并去重共 **`415`** 种；对照 `compiled/passives.json`，唯一缺失项为：
  - **`Passive.Overdrive_DamageUp`**（ID `57000002`，在全部 `388` 个风格中出现）
  - 语义：全风格通用的“OverDrive 中伤害提升 +10%”
  - 关键字段：`timing="OnOverdriveStart"`, `skill_type="DamageUpByOverDrive"`, `power=[0.1, 0.0]`, `exitCond="OverDriveEnd"`（剔除 `in_date` 后玩法字段结构唯一）
- 通过全文检索确认，`raw/passives.json` 与 `raw/styles.json` 的独立顶层字段形式中均未直接收录同名独立条目（仅在内嵌结构引用中出现），因此仅靠解析 `raw/passives.json` 会漏掉该被动。

#### 代码根因定位
- `backend/hbr-data-pipeline/src/main/java/com/hbr/planner/pipeline/compile/MasterDataCompiler.java`（L53）：
  - 当前实现为 `List<CompiledPassive> passives = entities.passives(JsonSupport.read(rawDir.resolve("passives.json")));`，仅从单一数据源 `raw/passives.json` 编译被动，未扫描 `raw/styles.json` 中内嵌但未出现在 `raw/passives.json` 的被动做差集补采。

#### 结算口径与模拟器风险
- 根据 `伤害计算逻辑.md`（L252）与 `data/raw/battle_config.json`（`over_drive_damage_up_rate: [1000, 2000, 3000]` → `[1.1, 1.2, 1.3]`），OD 增伤**已由独立 `odMul` 乘区**（`DefaultActionResolver.java` L608–L620）统一结算，**不应再叠入被动加攻区**。
- **模拟器隐患**：
  - `DefaultTurnFlow.java`（L282）目前尚未触发 `ON_OVERDRIVE_START`（编译产物中另有 11 条此类被动）；
  - `DefaultEffectApplier.java`（L685–L691）的 `attackType(...)` 会把 `AttackModMode.DAMAGE_UP_BY_OVERDRIVE` 回落为普通 `"AttackUp"`；
  - `DefaultStatusEngine.java`（L61–L64）与 `DefaultStatusEngineTest.java`（L473–L491）明确不对 `EffectExitCond.OVER_DRIVE_END` 做过期清理。
  - 若未来接通 `ON_OVERDRIVE_START` 且未做跳过处理，补录后的 `Passive.Overdrive_DamageUp` 会导致全员每次开 OD 叠加**永不过期的 +10% `AttackUp`**。

#### 分阶段影响面
- **Phase 3（现状）**：当前 6 套黄金轴期望值为 `hbr-core` 独立推导值，前后端与测试间内部自洽。
- **Phase 4（求解器 / 实测校准）**：若补录后未在模拟器侧跳过 `DAMAGE_UP_BY_OVERDRIVE`，未来接通 `ON_OVERDRIVE_START` 时会引发双算与永久驻留 Bug。
- **Phase 5（前端）**：补录后角色被动列表可完整展示该通用被动条目。

#### 具体修复建议与验收门禁
1. 在 `MasterDataCompiler` 中编译完 `raw/passives.json` 后，扫描 `raw/styles.json` 内嵌被动对象，按 `label` 对 `passives` 做差集补录 `Passive.Overdrive_DamageUp`（使用独立 ID `57000002`，不与风格被动冲突），以满足 D1 的 `100%` 引用完整性与 Phase 5 展示。
2. **必须在 `DefaultEffectApplier` 中将 `AttackModMode.DAMAGE_UP_BY_OVERDRIVE` 显式作为 no-op 跳过**（同步补单测），防止后续接入 `ON_OVERDRIVE_START` 时造成双算或永不过期的 `AttackUp`。
3. 在 `CompiledMasterDataGateTest.java` 增加断言：`raw/styles.json` 引用的被动 `label` 集合（415 种）应被 `compiled/passives.json` 完整覆盖（差集为空）。
4. 重新编译刷新 `data/compiled/passives.json`、`styles.json` 与 `manifest.json`。

---

### 3.3 D3：`TTojoSkill08`（魅惑之眸）等复合技能时序归类异常

#### 现象与实测数据
- `TTojoSkill08`（ID `46001414`，归属风格 `TTojo09` / `1001409`）技能描述为：“下降敌方的防御力与火属性防御力 2 回合，用火焰子弹攻击”。
- 上游 `raw/skills.json` 中，`TTojoSkill08` 共含 **4 个 `parts`**：
  - `part[0]`：`AttackSkill`（Fire）
  - `part[1]`：`DefenseDown`
  - `part[2]`：`DefenseDown`（Fire）
  - `part[3]`：`ConfusionRandom`
  后三者的 `hits` 均为 `[{id: 99, type: "Main", power_ratio: 0.0}]`（而非 `Before`）。
- 编译产物将其归为 `preEffects: []`、`attackParts: [1]`、`postEffects: [3]`。
- 全库同类统计：
  - `DefenseModifier`：`40` 段落在 `preEffects`（`hits.id=1/2, phase=BEFORE`）；`50` 段落在 `postEffects`（含 `33` 段 / `28` 个技能为 `hits.id=99, phase=MAIN`）。
  - 全库含攻击段技能的 `postEffects` 中，`hits(id=99, phase=MAIN)` 共 **`94`** 段（除 `DefenseModifier` 33 段外，还含 `StatusAilment` 28、`AttackModifier` 13、`WeaknessAndResistModifier` 10、`TokenEffect` 5、`HealDp` 3、`DefenseUtility` 2）。

#### 代码根因定位
- `backend/hbr-data-pipeline/src/main/java/com/hbr/planner/pipeline/normalize/SkillNormalizer.java`：
  - `arrange(...)`（L170–L208）的默认规则为：`Before` → `preEffects`、`After` → `postEffects`、`Main` 则按与 `firstAttack` 的相对下标决定前后位置；因为 `TTojoSkill08` 的降防段排在攻击段之后且标为 `Main`，被归入 `postEffects`。
  - `loadOverrides(Path directory)`（L47–L57）已实现 `PartOrderOverride` 读取逻辑（读取目录下的 `skill-part-order.json`，格式为 `Map<String, PartOrderOverride>`），当前 `data/overrides/` 目录仅含 `.gitkeep`。
  - **空指针与静默丢弃隐患**：`addIndexes(...)`（L244–L250）未对 `indexes == null` 判空（若 JSON 省略 `postEffects` 或写 `null` 会直接抛 `NullPointerException`），且 `arrange(...)` 仅拷贝覆写中列出的下标，未校验是否覆盖全部 `parts` 与存在重复——遗漏下标会被静默丢弃。
- **CLI 默认未启用 `data/overrides`**：
  - `backend/hbr-data-pipeline/src/main/java/com/hbr/planner/pipeline/DataPipelineCli.java`（L54）中 `overridesValue` 默认为 `null`；
  - `backend/hbr-data-pipeline/src/main/java/com/hbr/planner/pipeline/CompileMain.java`（L20–L31）也未默认传入 `--overrides-dir data/overrides`。因此即便写入了 `data/overrides/skill-part-order.json`，不修改默认值或显式传参时**完全不会生效**。
- 现有测试已固化当前归类行为，且未传入 `overridesDir`：
  - `backend/hbr-data-pipeline/src/test/java/com/hbr/planner/pipeline/PipelineCoreTest.java`（L88 使用 `new SkillNormalizer(mapper)`；L93–L95 断言 `tojo.preEffects().isEmpty()` 与 `tojo.postEffects().size() == 3`）；
  - `backend/hbr-data-pipeline/src/test/java/com/hbr/planner/pipeline/RawCorpusCompilationTest.java`（L23 传入 `compile(raw, out, null, true)`；L36–L37 断言 `tojo.postEffects().size() == 3`）。

#### 分阶段影响面
- **Phase 3（现状）**：黄金轴已避开 `TTojoSkill08`，改用 `TTojoSkill04` 与 `MAikawaSkill54` 验证先降防后攻击时序，当前回归全绿。
- **Phase 4（模拟器 / 求解器）**：对于实际游戏机制为“先降防后攻击”却被归入 `postEffects` 的技能，模拟器执行时**该次攻击吃不到自身施加的降防**，导致单发伤害与总伤低估，求解器在筛选减防兼输出技能时也会低估其价值。
- **Phase 5（前端）**：逐回合详表的乘区拆解视图中，这类技能当次出手不会显示其自身提供的降防乘区。

#### 具体修复建议与验收门禁
1. **不要直接一刀切修改全局 `hits.id=99` 默认规则**：全库 `postEffects` 中混含了真正的“先攻击后效果”技能，盲目改全局规则会误伤正常技能。
2. 补强 `SkillNormalizer` 覆写健壮性：
   - 对 `PartOrderOverride` 三个列表（`preEffects` / `attackParts` / `postEffects`）做 `null` 安全处理；
   - 增加覆写下标完备性与去重校验，防止漏配下标导致静默丢弃 `part`。
3. 在 `DataPipelineCli` / `CompileMain` 默认启用 `data/overrides`（或在调用编译时显式传入 `--overrides-dir data/overrides`）。
4. 逐个核实 `hits.id=99, type="Main"` 的 94 段后置效果（优先核实 28 个降防技能）在游戏实测中的真实结算顺序：确认属于先效果后攻击的，写入 `data/overrides/skill-part-order.json`。`TTojoSkill08` 的完整 4 段示例（须保留 `part[3]` 的 `ConfusionRandom`）：
   ```json
   {
     "TTojoSkill08": {
       "preEffects": [1, 2],
       "attackParts": [0],
       "postEffects": [3]
     }
   }
   ```
5. 同步更新 `PipelineCoreTest.java`（L88 传入 `data/overrides` 并更新 L93–L95 断言）与 `RawCorpusCompilationTest.java`（L23 传入 `data/overrides` 并更新 L36–L37 断言），同时补充 `skill-part-order.json` 生效与异常下标校验测试。
6. 重新编译刷新 `data/compiled/skills.json` 与 `manifest.json`。

---

## 4. 关联语义差异备忘（W1～W4，非编译损坏）

以下 4 项在 [p3-golden-scenarios.md](./.codex-tasks/p3-golden-scenarios.md) 中同样被记录，属于上游元数据表达方式差异，**Phase 3 模拟器已完成适配，Phase 4 后端装配层仍需保持一致**：

| 编号 | 现象摘要 | Phase 3 状态 | Phase 4 注意事项 |
|---|---|---|---|
| **W1** | 常规 Buff/Debuff 技能的 `specialStatusLabels` 全为空 | `DefaultEffectApplier.resolveStatus`（L430–L470）与 `StatusApplication` 当前**仅按 `primitive` 派生的 `type` 映射，完全未传递或使用 `part.elements()`** | 不可假设模拟器状态层已按属性维度区分；Phase 4 若需区分属性 Buff/Debuff 或做“终态乘区配方估价”，须同步补齐 `elements` 维度 |
| **W2** | 4 个非标准标签（`Virus` / `DefenseDown` / `Venom` / `Restraint`）直接写了 `type` | `StatusCatalog` 已提供 `findByType` 回退索引 | 复用 `StatusCatalog`，勿另建仅按 `label` 的字典 |
| **W3** | 少数特殊原语（如 `SkillFormControl`、`AdditionalHitTrigger`、`IgnoreEShieldElement`、`BorderRefPDownByAdmiral`）的 `power`/`value` 为 `[0, 0]` | `BorderRefPDownByAdmiral` 已改读 `dv` 字段；`IgnoreEShieldElement` 已在 `DefaultActionResolver` 处理 | 求解器启发式勿用 `power > 0` 粗暴过滤这类技能 |
| **W4** | `enemies.json` 中 40 个无盾多管血 Boss 真实 HP 仅在 `hpBars[]`；59 个带 `elementShield` 的高分 Boss 无一同时具有非零 DP；常规高分 Boss 真实难度数值在 `score_attack.battles[]` | `EnemyBarController` 与 `EnemySetup` 已支持空 `dpBars`，但 **`ScoreAttackBattleIr` 覆盖逻辑目前仅在测试类 `GoldenRotationLoader.java`（L148–L180）中实现，`EnemySetup.fromCompiled` 生产代码尚未内置** | `hbr-server` 载入高分挑战时须正式补齐 `ScoreAttackBattleIr`（`dpList`/`hpList`/`borderList`/`atkRateList`）对 `CompiledEnemy` 模板值的覆写 |

---

## 5. 推荐执行顺序与验证命令

### 推荐顺序
1. **第一步（Phase 4 开工前）**：
   - 修复 **D1**：先在 `EntityNormalizer.passives(...)` 生成全局唯一整数 ID 消除 45 组重复 ID / `.5` 浮点截断，再在 `EntityNormalizer.styles(...)` 按 `(styleId, label)` 映射 `passiveIds`；
   - 修复 **D2**：在 `MasterDataCompiler` 补录 `Passive.Overdrive_DamageUp`（ID `57000002`），同时在 `DefaultEffectApplier` 将 `AttackModMode.DAMAGE_UP_BY_OVERDRIVE` 显式作为 no-op 跳过；
   - 在 `CompiledMasterDataGateTest` 补齐 `passives.id` 0 重复、`styles.passiveIds` 100% 命中、`raw/styles.json` 415 种 `label` 全覆盖门禁。
2. **第二步（按实测推进）**：针对 **D3** 为 `SkillNormalizer.addIndexes` 补 `null` 安全与下标完备性/去重校验，在 `DataPipelineCli` / `CompileMain` 默认启用 `data/overrides`，按实测维护 `data/overrides/skill-part-order.json`（含 `TTojoSkill08` 的 `"postEffects": [3]`），并同步更新两处单测（传 `overridesDir` 与断言）。
3. **第三步（刷新产物与全仓回归）**：离线重编 `data/compiled/` 并跑通全模块测试（留意重编前确认本地 `data/raw/` 缓存完整，避免误覆写）。

### 参考命令（Windows PowerShell，JDK 25）
```powershell
$env:JAVA_HOME = 'D:\Java25'

# 1. 重新运行数据编译（编译入口：com.hbr.planner.pipeline.CompileMain，默认输出 data/compiled）
# 注意：本地重编必须显式传 --offline（否则会联网拉取 master.hbr.quest）；
# 在 DataPipelineCli/CompileMain 默认值修复前，还须显式传 --overrides-dir data/overrides。
# 示例：--offline --overrides-dir data/overrides

# 2. 单独验证 hbr-data-pipeline 门禁与单测
mvn -f backend\pom.xml -pl hbr-data-pipeline -am test

# 3. 全模块回归（含 Phase 3 黄金轴；性能阈值按需覆盖）
mvn -f backend\pom.xml "-Djacoco.skip=true" "-Dhbr.perf.maxMillis=0.25" test
```

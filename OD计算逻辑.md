# OD 计算逻辑说明

本文档整理了 `hbr_calc_web` 项目中所有与 **OverDrive（OD）** 相关的计算逻辑。项目内共有 **4 处** OD 计算实现：3 处单次行动 OD 产出计算器（主用 2 处基于 `Copy-OD.xlsx`，引擎遗留 1 处基于 `Ori.xlsx`），以及 1 处排轴表的逐回合 OD 累计/上限/消耗与单位换算引擎。

## 1. 源码定位

| 场景 | 文件路径 | 核心函数 / 组件 | 数据源 |
|---|---|---|---|
| 额外功能 · 便捷 OD 计算 | `src/components/ExtraFeatures/ExtraFeatures.tsx` | `ODCalculator` | `Copy-OD.xlsx` |
| 排轴表 · 浮动 OD 计算面板 | `src/components/TurnPlanner/TurnPlanner.tsx` | `calcODRow`、`ODPanel` | `Copy-OD.xlsx`（多行扩展） |
| 伤害计算引擎内置 OD | `src/engine/damage.ts` | `calcOD`（由 `calculateAll` 调用） | `Ori.xlsx` |
| 排轴表 · 回合 OD 演进与单位切换 | `src/engine/turnPlanner.ts` | `computeTurnPlanner`、`convertODMode` | `TL.xlsx` / ex 打分规则 |

---

## 2. 便捷 OD 计算（`ExtraFeatures.tsx` — Copy-OD 方法）

### 2.1 输入参数

| 字段 | UI 标签 | 默认值 | 可选范围 / 单位 | 说明 |
|---|---|---|---|---|
| `origHit` | 原始 hit 数 | `0` | 整数 | 技能自身原始 Hit 数（决定耳环系数） |
| `addHit` | 附加连击数 | `0` | 整数 | 连击珠/连击 buff 带来的额外 Hit 数（不影响耳环系数） |
| `fixedOD` | 固定 OD% | `0` | 百分比数值（如 `50` 表示 50%） | 技能自带的直充 OD（如加速/直充技） |
| `targets` | 目标数 | `1` | 整数 | 命中的敌方目标数量（仅乘在 Hit 充能项上） |
| `earring` | 耳环系数% | `15` | `0 / 10 / 12 / 15` | OD 耳环满段加成百分比 |
| `odRate` | 目标 OD 率% | `100` | 百分比数值（如 `100` 表示 100%） | 敌方受击 OD 获取倍率（如 100%、50%） |
| `odRise` | 额外 od 上升量% | `0` | 百分比数值 | 词条 OD 上升量（如 12%）或被动（如 baboo 20%） |
| `resist` | 耐性 | `false` | 布尔开关 | 敌方抗性：Hit 充能归零，但固定 OD 及其耳环系数保留 |

### 2.2 计算流程

```mermaid
flowchart TD
    A["输入 origHit, earring, odRise"] --> B["按 origHit 插值计算耳环加成 e"]
    B --> C["实际 OD 上升量 J = 1 + e/100 + odRise/100"]
    C --> D["固定直充项 part1 = round(fixedOD × J × 100 + 1e-9) / 100"]
    C --> E["单Hit基础值 j25 = floor(J × 2.5 × 100) / 100"]
    E --> F["乘目标OD率并截断 singleHit = floor(j25 × odRate) / 100"]
    F --> G["Hit充能项 part2 = (origHit + addHit) × (resist ? 0 : 1) × singleHit × targets"]
    D --> H["实际 OD% = part1 + part2"]
    G --> H
    H --> I["等效实际 Hit 数 = (实际 OD% / 100) × 40"]
```

### 2.3 精确公式

1. **耳环实际加成百分比 $e$**（1 hit 起步 5%，10 hit 及以上封顶为 `earring`，中间线性插值）：

$$e = \begin{cases} \text{earring}, & \text{origHit} > 9 \\ 0, & \text{origHit} = 0 \text{ 或 } \text{earring} = 0 \\ \dfrac{\text{origHit} - 1}{9} \times (\text{earring} - 5) + 5, & 1 \le \text{origHit} \le 9 \text{ 且 } \text{earring} \ne 0 \end{cases}$$

> 当 `earring = 15` 时，1~10 hit 对应的 $e$ 分别为：`5.000%`、`6.111%`、`7.222%`、`8.333%`、`9.444%`、`10.556%`、`11.667%`、`12.778%`、`13.889%`、`15.000%`。

2. **实际 OD 上升量系数 $J$**（保持完整双精度，不预先截断）：

$$J = 1 + \frac{e}{100} + \frac{\text{odRise}}{100}$$

3. **固定 OD 直充项 `part1`（单位：百分点）**：

$$\text{part1} = \frac{\operatorname{round}(\text{fixedOD} \times J \times 100 + 10^{-9})}{100}$$

- 严格对应 Excel 的 `ROUND(..., 2)`（四舍五入到 2 位小数，加 `1e-9` 抵消 IEEE-754 浮点误差）。
- **耐性（`resist`）不使 `part1` 归零**，且 `origHit` 推导出的耳环系数 $J$ 依然作用于 `fixedOD`。

4. **Hit 充能项 `part2`（单位：百分点）**：

每段 Hit 基础充能 `2.5%`，经历**两次向下截断**：

$$j_{25} = \frac{\lfloor J \times 2.5 \times 100 \rfloor}{100}$$

$$\text{singleHitOD} = \frac{\lfloor j_{25} \times \text{odRate} \rfloor}{100}$$

$$\text{part2} = (\text{origHit} + \text{addHit}) \times (\text{resist} \ ? \ 0 : 1) \times \text{singleHitOD} \times \text{targets}$$

> 注：`j25 * odRate` 中 `odRate` 是百分比数值（如 `100`），先取 `Math.floor` 再除以 `100`，等价于将 `j25 * (odRate / 100)` 向下截断至小数点后 2 位。

5. **最终输出**：
   - **实际 OD 上升量**：`J`（展示 4 位小数）
   - **实际 OD%**：`n = (part1 + part2) / 100`，展示 `(n * 100).toFixed(2) + '%'`
   - **实际 hit 数（参考）**：`actualHits = n * 40`（按 `1 Hit = 2.5% OD` 换算），展示 3 位小数

---

## 3. 排轴表浮动 OD 计算面板（`TurnPlanner.tsx` — `calcODRow`）

排轴页右侧悬浮的「OD 计算」面板支持多行技能分别计算并自动求和，核心算法与便捷 OD 计算一致，但有以下扩展与差异：

1. **参数拆分**：
   - 全局属性 `ODShared`：`targets`（默认 `1`，四舍五入为整数）、`odRate`（默认 `100`）、`odRise`（全局额外 OD 上升量%，默认 `0`）。
   - 单行属性 `ODRow`：`origHit`、`addHit`、`fixedOD`、`earring`（布尔开关：`true` 固定按 **`15%`**，`false` 按 **`0%`**，不可选 10%/12%）、`extraODRise`（单行额外 OD 上升量%，默认 `0`）、`resist`（抗性，默认 `false`）。
2. **系数 $J$ 叠加单行额外上升量**：
   $$J = 1 + \frac{e}{100} + \frac{\text{odRise} + \text{extraODRise}}{100}$$
3. **向下截断均增加 `+ 1e-9` 浮点防抖**：
   - `j25 = Math.floor(J * 2.5 * 100 + 1e-9) / 100`
   - `part2 = resist ? 0 : (origHit + addHit) * Math.floor(j25 * odRate + 1e-9) / 100 * targets`
   （相比 `ExtraFeatures.tsx` 中未加 `1e-9` 的版本，在如 `1.1056 × 2.5 = 2.764` 或二进制尾数偏小的精确边界上更稳健。）
4. **多行汇总**：
   $$\text{totalOD} = \sum_k n_k$$
   可在面板顶部/结果标签点击切换显示「百分比%」`(totalOD * 100).toFixed(2)%` 或「hit 数」`(totalOD * 40).toFixed(3)`。

---

## 4. 伤害计算引擎内置 `calcOD`（`src/engine/damage.ts`）

`calculateAll` 内部仍会调用 `calcOD(od)`（移植自早期的 `Ori.xlsx`，当前伤害计算页面未暴露其输入项，以全 0 传入）。其公式与 `Copy-OD` 方法存在几处明显差异：

1. **耳环系数计算**：
   $$e = \begin{cases} 0, & \text{earringCoeff} = 0 \\ \text{earringCoeff}, & \text{origHit} > 9 \\ 5, & \text{origHit} = 0 \text{ 且 } \text{earringCoeff} \ne 0 \\ \dfrac{\text{origHit} - 1}{9} \times (\text{earringCoeff} - 5) + 5, & 1 \le \text{origHit} \le 9 \end{cases}$$
   $$J = 1 + \frac{e}{100}$$
   > 注意：`origHit === 0` 且装了耳环时，此处给 **`5%`**（而非 `0%`）。
2. **OD 产出计算**（无 `targets` / `odRate` / `odRise` / `resist`）：
   $$\text{odPercent} = \operatorname{roundDown}_2(\text{fixedOD} \times J) + (\text{origHit} + \text{addHit}) \times \operatorname{roundDown}_2(J \times 2.5)$$
   $$\text{odHit} = \text{odPercent} \times 0.4$$
   > 注意：此处 `fixedOD` 项使用**向下截断** `roundDown`，而非 `Copy-OD` 的四舍五入 `Math.round`。

---

## 5. 排轴表回合 OD 演进与单位换算（`src/engine/turnPlanner.ts`）

排轴表（`computeTurnPlanner`）不负责算单技能怎么产 OD，而是把每回合手动填入的 OD 产出做**逐回合累积、溢出丢弃、开 OD 扣除、上限截断**。

### 5.1 模式与上限

| 模式 | `exScore` | 最大 OD 档位 `maxODLevel` | 百分比模式 `odMode` | Hit 数模式 `odMode` | 单档 OD 消耗 `odMode / maxODLevel` |
|---|---:|---:|---:|---:|---:|
| 普通打分 | `false` | `3`（OD1~OD3） | `300`（300%） | `120`（120 hits） | `100%` 或 `40 hits` |
| ex 打分 | `true` | `5`（OD1~OD5） | `500`（500%） | `200`（200 hits） | `100%` 或 `40 hits` |

### 5.2 逐回合结算规则

维护内部辅助量 `odAssist`（初值 `0`，允许记录未截断的临时溢出值）。对第 $t$ 回合（$t = 0, 1, \dots$）：

1. **解析 OD 档位与消耗**：
   - 从 `roundLabel` 按 `OD5 → OD4 → OD3 → OD2 → OD1` 优先顺序提取档位 `odLevel`（未匹配为 `0`）。
   - `odCost = odLevel ? (odMode / maxODLevel) * odLevel : 0`。
2. **开 OD 扣除（仅当标签包含 `'OD'` 且不包含 `'OD内'` 时触发）**：
   - 不区分前置/后置，先丢弃上一回合累积的溢出部分，再扣除本档消耗：
     $$\text{odAssist} \leftarrow \min(\text{odAssist},\; \text{odMode}) - \text{odCost}$$
3. **累加本回合 OD 获得（所有回合均累加，包括 `'OD内'` 回合）**：
   - 行动产出 `frontOD`：
     - 传统模式（`squadTable = false`）：前排 3 格 `frontActions` 的 `odGain` 之和。
     - 部队量表模式（`squadTable = true`）：仅累加 `charIndex >= 0`（已选角色）的行动格的 `odGain`。
   - 全局默认被动：`passiveBonus = (t === 0) ? defaultPassiveOD : 0`（**仅在首回合 $t = 0$ 计入一次**）。
   - 更新辅助量与截断展示值：
     $$\text{odAssist} \leftarrow \text{odAssist} + \text{frontOD} + \text{jailOD} + \text{passiveOD} + \text{pursuitOD} + \text{passiveBonus}$$
     $$\text{odCapped} = \min(\text{odAssist},\; \text{odMode})$$

### 5.3 单位换算（`convertODMode`）

- 判定形式：`mode >= 300` 为百分比形式，否则为 Hit 形式。
- **跨单位切换**（百分比 ↔ Hit）：对轴内所有 OD 字段乘以 `ratio = newMode / oldMode`（如 `300 → 120` 乘 `0.4`，`120 → 300` 乘 `2.5`），四舍五入至 6 位小数防累积浮点误差。换算覆盖 `defaultPassiveOD`、各回合 `jailOD / passiveOD / pursuitOD`、`frontActions[].odGain` 与 `squadActions[].odGain`。
- **同单位切普通/ex**（`300 ↔ 500` 或 `120 ↔ 200`）：仅更新 `odMode` 上限，不缩放任何已有数值。

---

## 6. 三处单次 OD 产出计算器对比

| 对比项 | 便捷 OD 计算（`ExtraFeatures.tsx`） | 排轴浮动 OD 面板（`TurnPlanner.tsx`） | 引擎内置 `calcOD`（`damage.ts`） |
|---|---|---|---|
| 耳环系数选项 | `0 / 10 / 12 / 15` | 勾选 `15` / 未勾选 `0` | 任意数值 `earringCoeff` |
| `origHit = 0` 且有耳环 | 耳环加成 = `0%` | 耳环加成 = `0%` | 耳环加成 = **`5%`** |
| 固定 OD 直充取整 | `Math.round(..., 2)`（+`1e-9`） | `Math.round(..., 2)`（+`1e-9`） | `roundDown(..., 2)`（向下截断） |
| `j25` / `odRate` 截断防误差 | `Math.floor`（无 `1e-9`） | `Math.floor(... + 1e-9)` | `roundDown`（无 `odRate`） |
| 额外 OD 上升量 | 支持单一 `odRise` | 支持全局 `odRise` + 单行 `extraODRise` | 不支持 |
| 目标数 / 目标 OD 率 / 耐性 | 全部支持 | 全部支持 | 不支持 |
| 多行自动求和 | 单次计算 | 支持多行求和 | 单次计算 |

---

## 7. 数值验算示例（便捷 OD 计算）

假设参数：`origHit = 4`，`addHit = 3`，`fixedOD = 20`，`targets = 2`，`earring = 15`，`odRate = 100`，`odRise = 12`，`resist = false`：

1. **耳环加成**：$e = \dfrac{4 - 1}{9} \times (15 - 5) + 5 = \dfrac{30}{9} + 5 = 8.3333\dots\%$
2. **实际 OD 上升量**：$J = 1 + 0.083333\dots + 0.12 = 1.203333\dots$
3. **固定 OD 项**：$\text{part1} = \operatorname{round}(20 \times 1.203333\dots \times 100) / 100 = 24.07$（即 `24.07%`）
4. **单 Hit 充能**：
   - $j_{25} = \lfloor 1.203333\dots \times 2.5 \times 100 \rfloor / 100 = \lfloor 300.8333\dots \rfloor / 100 = 3.00$
   - $\text{singleHitOD} = \lfloor 3.00 \times 100 \rfloor / 100 = 3.00$
5. **Hit 充能项**：$\text{part2} = (4 + 3) \times 1 \times 3.00 \times 2 = 42.00$（即 `42.00%`）
6. **总输出**：
   - 实际 OD% = `24.07 + 42.00 = 66.07%`
   - 等效实际 Hit 数 = `0.6607 × 40 = 26.428`

若开启 **耐性**（`resist = true`）：
- `part2` 归 `0`，但 `part1` 仍为 **`24.07%`**（等效 `9.628 hits`），因为 `origHit = 4` 的耳环加成仍然对 `fixedOD = 20` 生效。

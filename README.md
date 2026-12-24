# HBR 自动排轴系统

[炽焰天穹（Heaven Burns Red）](https://heaven-burns-red.com/) 自动排轴系统 —— 独立单仓项目。
当前处于 **Phase 0（单仓骨架与工具链）** 阶段：打通后端多模块工程、薄前端、OpenAPI 类型生成与单 JAR 打包流水线。

## 架构与技术栈

**后端**（`backend/`，Maven 7 模块聚合工程）

- Spring Boot 4 + JDK 25，序列化统一 Jackson 3（`tools.jackson.*`）
- `springdoc-openapi` v3 暴露 OpenAPI 契约
- 单文件嵌入式 SQLite（`org.xerial:sqlite-jdbc` + Spring `JdbcClient`），运行期库文件 `data/storage/hbr-planner.db`

| 模块 | 职责 |
|---|---|
| `hbr-model` | 共享不可变领域 IR、战斗常量、编译产物模型 |
| `hbr-core` | 纯数学内核：伤害、Copy-OD、逐 Hit 破盾与破坏、受击、打分、浮动概率、白值计算 |
| `hbr-dsl` | 条件表达式手写递归下降 Lexer/Parser + JDK 25 `sealed interface` AST 求值器 |
| `hbr-data-pipeline` | 拉取 master.hbr.quest → 静态扫描审计 → 编译精简 IR |
| `hbr-simulator` | 确定性战斗状态机 |
| `hbr-solver` | 自动排轴引擎（Beam Search + 剪枝 + Top-K 后评估） |
| `hbr-server` | Spring Boot WebMVC + OpenAPI + SQLite + 静态资源打包宿主 |

**前端**（`web/`，单 Vite 应用）

- React + TypeScript + Tailwind CSS + shadcn/ui + TanStack Query + Zustand
- 薄前端模式：不含任何游戏数学公式与全量元数据，全部计算走后端 API
- 接口类型由后端 OpenAPI 经 `openapi-typescript` **单向生成**，杜绝双端 DTO 漂移

**目录结构**

```text
.
├── backend/                   # Maven 多模块聚合工程（Spring Boot 4 + JDK 25）
├── web/                       # 单 Vite 前端应用
├── data/
│   ├── raw/                   # master.hbr.quest 原始缓存（不入库）
│   ├── overrides/             # 上游元数据勘误/特例补丁
│   ├── compiled/              # hbr-data-pipeline 编译产物 JSON（启动载入 JVM 内存）
│   ├── golden-rotations/      # 黄金实战轴回归用例 JSON
│   └── storage/               # 运行期 SQLite（hbr-planner.db，不入库）
├── .github/workflows/
│   ├── ci.yml                 # 后端测试 + 前端类型/构建 + 单 JAR 内嵌校验
│   └── sync-master.yml        # 定时检查 /v1/latest.json 并自动提 PR
└── 自动排轴项目落地计划.md      # 架构设计与分阶段落地计划
```

## 环境要求

- JDK 25（推荐 Temurin 25）
- Maven 3.9+
- Node.js 24+ 与 npm

## 本地开发

**启动后端**（默认端口 `8080`）

```bash
mvn -f backend/pom.xml -pl hbr-server -am spring-boot:run
```

Phase 0 关键端点：

- `GET /api/v1/health` —— 健康检查
- `GET /api/v1/catalog/index` —— 轻量名称/译名/图标索引
- `GET /v3/api-docs` —— OpenAPI 文档
- `/swagger-ui` —— Swagger UI

**启动前端**（Vite 开发服务器端口 `5173`）

```bash
cd web && npm install && npm run dev
```

开发期 Vite 已配置反向代理，将 `/api`、`/v3/api-docs`、`/swagger-ui` 转发到 `http://localhost:8080`。

**生成前端接口类型**（需后端运行中）

```bash
cd web && npm run api:gen
```

产物：`web/src/api/generated/schema.d.ts`

**常用检查**

```bash
# 后端测试
mvn -f backend/pom.xml -B test

# 前端类型检查与构建
cd web && npm run typecheck && npm run build
```

## 单可执行 JAR 构建与运行

1. 先构建前端静态产物 `web/dist`：

   ```bash
   cd web && npm ci && npm run build
   ```

2. Maven 打包（检测到 `web/dist/index.html` 时自动激活 `bundle-web` profile，把前端内嵌到 `BOOT-INF/classes/static/`）：

   ```bash
   mvn -f backend/pom.xml -B package -DskipTests
   ```

3. 一键启动（开启 JDK 25 紧凑对象头）：

   ```bash
   java -XX:+UseCompactObjectHeaders -jar backend/hbr-server/target/hbr-planner.jar
   ```

## 相关文档

- [自动排轴项目落地计划.md](./自动排轴项目落地计划.md)
- [伤害计算逻辑.md](./伤害计算逻辑.md)
- [OD计算逻辑.md](./OD计算逻辑.md)
- [加权破坏计算逻辑.md](./加权破坏计算逻辑.md)
- [受击伤害计算逻辑.md](./受击伤害计算逻辑.md)

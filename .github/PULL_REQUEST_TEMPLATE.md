## 改了什么

<!-- 1-3 句话。如有界面变化，贴一张截图更直观 -->

## 为什么改

<!-- 对应哪个 Issue，或者解决了什么具体问题 -->

<!-- 如果没有对应 Issue，请先开一个再提 PR，说明动机和范围 -->

## 怎么验证的

<!-- 写了测什么比写「测试通过」有用得多 -->

1.
2.
3.

## 自查

- [ ] 没有提交签名证书与口令（`app/keystore/`、`*.jks`、`keystore.properties`）
- [ ] 没有提交构建产物与截图（`dist/`、`build/`、`shots/`）
- [ ] 构建通过（`./gradlew :app:assembleDebug` 或 `./scripts/release.sh --dry-run`）
- [ ] 改了按键行为 → 已同步更新 `README.md` 的「按键语义」表与 `HANDOFF.md` §3
- [ ] 走过一遍 [HANDOFF.md §7](https://github.com/SAGE557-TECH/sage-keyphone/blob/master/HANDOFF.md) 的验收清单
- [ ] 没有新增 `!!` 断言、没有吞异常、没有主线程 IO
- [ ] 一个 PR 只做一件事，变更文件数 < 50

## 破坏性变更

<!-- 改了按键语义 / 数据结构 / 权限时必填：用户会感知到什么变化、怎么迁移 -->

- [ ] 无
- [ ] 有，说明：

Fixes #

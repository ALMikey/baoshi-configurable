# baoshi-configurable

适用于 Uranium 1.7.10 的可配置宝石镶嵌插件。

## 暴击宝石（2.4.0）

新增五级暴击宝石，暴击概率依次为 `3% / 6% / 10% / 15% / 20%`。宝石只向武器 Lore 写入 `暴击概率:` 属性，实际暴击判定由 NewCustomCuiLianPro 完成，baoshi 不会重复计算伤害。

管理员获取命令：

```text
/baoshi 6 <1-5> <玩家名>
```

首次运行 2.4.0 或执行 `/baoshi reload` 时，插件会把缺失的 `gems.baoji` 和命令顺序追加到旧配置中，不会覆盖其他已有配置项。

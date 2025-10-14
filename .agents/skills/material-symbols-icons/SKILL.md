---
name: material-symbols-icons
description: 在 MIOBox 中新增、删除或更新 Material Symbols 图标时使用。图标由 tools/fetch_material_icons.py 从 Google Fonts 生成，禁止手写图标或引入 material-icons-extended。当用户要求加图标、换图标或重新生成图标包时使用。
---

# 生成 Material Symbols 图标

`app/src/main/java/u9521/mioBox/ui/icons/` 下的图标与 `MaterialSymbols.kt` 均由脚本生成，禁止手写 `ImageVector` 或引入 `material-icons-extended`。

## 步骤

1. 在 `tools/icons.toml` 添加 `[[icons]]`（官方 `snake_case` 名称）。
2. 运行生成脚本（需联网与 Python 3.11+）：
   ```sh
   python3 tools/fetch_material_icons.py
   ```
3. 如需在调试图标目录展示，将新图标同步加入 `ui/icons/IconCatalog.kt` 的 `BreezeIconGroups`。

## 常用参数与约束

```sh
python3 tools/fetch_material_icons.py --icons home,info   # 仅刷新指定图标
python3 tools/fetch_material_icons.py --set wght=500      # 临时覆盖默认轴参数
python3 tools/fetch_material_icons.py --prune             # 删除已移出清单的生成文件
```

- `tools/icons.toml` 的 `[defaults]` 必须与 `ui/icons/MaterialSymbol.kt` 的 `SymbolStyle.FilledRounded` 一致。
- 变体轴（`opsz` / `wght` / `GRAD` / `FILL` / `ROND`）在生成期烘焙进路径，运行时不可变。
- 生成后按 `build-project` 编译确认无引用错误。

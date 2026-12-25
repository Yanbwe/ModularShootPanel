# 模块化射击：面板（ModularShoot: Panel）

基于 **NeoForge 1.21.1** 的模块化射击附属模组，在背包界面内提供一个枪械插件管理面板。

An addon mod for **NeoForge 1.21.1** extending [ModularShoot](https://github.com/Yanbwe/ModularShoot) — a gun-plugin management panel inside your inventory screen.

# 特色 / Features

## 插件面板 / Plugin Panel

打开背包即可在界面右侧看到目标枪械的插件面板：枪械名称、已装插件一览，以及每个插件分类（枪管、配件、魔法等）的容量占用一目了然。

Open your inventory and a panel appears beside it: the target gun's name, every installed plugin, and the fill state of each plugin category (barrel, accessory, magic, ...) at a glance.

## 目标枪械 / Target Gun

面板默认跟随主手装备的枪械；按住 **Shift + 中键** 点击背包中的任意枪械即可切换面板目标。

The panel follows your main-hand gun by default; **Shift + Middle-Click** any gun in your inventory to retarget it.

## 拖拽安装 / Drag & Drop Install

从背包拿起插件，拖到面板上对应的分类区即可安装。生存模式消耗手中材料，创造模式直接安装，无需打开任何合成界面。

Pick up a plugin from your inventory and drop it onto the matching category on the panel to install it — survival consumes the carried material, creative installs directly. No crafting menu involved.

## 点击拆卸 / Click to Uninstall

左键点击面板上的插件槽即可拆卸插件，物品自动返还背包；被锁定的插件无法拆卸。

Left-click a plugin slot on the panel to uninstall it and get the item back; locked plugins cannot be removed.

## 面板自定义 / Panel Customization

面板支持拖拽移动（位置自动保存）、折叠收起；显示时机、面板位置、安装区高亮均可在客户端配置中调整（`Options → Mods → 模块化射击：面板`）。

Drag the panel anywhere (position is saved automatically), collapse it to a title bar, and tune display mode, position and install-area highlight in `Options → Mods → ModularShoot: Panel`.

# 依赖 / Requirements

- **[ModularShoot](https://github.com/Yanbwe/ModularShoot)**（框架，必需 / required）(>=0.4.0)
- **LDLib2**（UI 库，必需 / required）

面板只通过 ModularShoot 的公共 API 接入，框架依赖从 Maven 仓库解析（本地开发用 mavenLocal，CI 用 GitHub Packages）。Panel 1.0.x 需要 ModularShoot 0.4.0 及以上版本，不兼容 0.3.x 及更早版本。

The panel integrates only through ModularShoot's public API and resolves it from Maven repositories (mavenLocal for local development, GitHub Packages in CI). Panel 1.0.x requires ModularShoot 0.4.0 or newer and is not compatible with 0.3.x or earlier.

# 许可证 / License

MIT

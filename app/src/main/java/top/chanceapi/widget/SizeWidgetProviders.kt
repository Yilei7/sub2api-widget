package top.chanceapi.widget

/**
 * 小米平板桌面不支持拖动改变第三方组件尺寸（其它安卓组件也一样），
 * 只能按添加时的规格摆放。所以额外注册几个固定尺寸的入口，
 * 目前只保留「标准 3×3」与「宽版 4×2」两个入口（平板列表实测最大只能放 4×2，更高的尺寸不会被列出）。
 * 逻辑完全复用 [UsageWidgetProvider]，只是声明的默认尺寸不同。
 */
class WideWidgetProvider : UsageWidgetProvider()

Power Age / IR_ElectricAge 模型追加包（示例）
=============================================

安装
  放进 mods 文件夹（优先级高于 mod 内置资源），
  或解压到 config/immersiverailroading/<任意文件夹>/ 。

目录结构
  assets/immersiverailroading/electricage/
    stick/column/<id>.json   立柱
    stick/pole/<id>.json     腕臂 / 横担
    stick/circuit/<id>.json  回路线支架（CIRCUIT 节点模型）
    wire/<id>.json           导线模型（须 1 格长、沿 +Z、原点居中）

wire 字段
  category      固定 "wire"
  model         同目录 obj 文件名
  display_name  界面显示名
  scale         可选，默认 1.0
  default       true = 刚性接触网的默认硬导线
  soft          true = 软导线（回路线 / 软垂线使用）
  messenger     true = 承力索（标准软接触网使用）

三种 wire 示例
  1) 硬导线（刚性接触网）
     {"category":"wire","model":"wire_h_1.obj","display_name":"刚性接触网","default":true}
  2) 软导线（回路线 / 软垂线）
     {"category":"wire","model":"wire_soft.obj","display_name":"软导线","soft":true}
  3) 承力索（标准软接触网）
     {"category":"wire","model":"wire_messenger.obj","display_name":"承力索","messenger":true}

  每个条目一个 json，模型/材质/贴图放同一 wire 目录。

材质
  obj 里的 mtllib 写同目录的 mtl 文件名；
  mtl 里的 map_Kd 写相对文件名（不要绝对路径）。

线网类型（扳手菜单，定义在 mod 内置 assets/irelectricage/catenary，不在本包内）
  标准软接触网   程序化接触线 + 吊弦；承力索优先用本包 messenger 模型，
                 没有则用程序化承力索（下垂 0.75% 跨距，钳制 0.05 ~ 0.8 格）
  软垂线         程序化下垂软线或本包 soft 模型（下垂 5% 跨距，钳制 0.4 ~ 5 格）
  刚性接触网     用 default 硬导线模型逐段直线拼接

回路线（任一端为 CIRCUIT 节点）始终是软线：
  有 soft 模型则用它沿抛物线下垂拼接，否则用程序化软线。
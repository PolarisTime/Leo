# [19.9.0](https://github.com/PolarisTime/Leo/compare/v19.8.0...v19.9.0) (2026-12-26)


### Features

* **market:** 打通全四维值映射并新增网价差异对账与新名称发现接口 ([fdc2494](https://github.com/PolarisTime/Leo/commit/fdc249447aa1423d9e4941960e317d361b3c3d0c))
* **print:** 打印渲染与套打导出支持按行指定本次打印件数（itemQuantitiesByItemId） ([94e67d6](https://github.com/PolarisTime/Leo/commit/94e67d6b0d0b4ff28591bd1b6765fc1b7d6e45d1))

# [19.8.0](https://github.com/PolarisTime/Leo/compare/v19.7.1...v19.8.0) (2026-12-26)


### Bug Fixes

* **collab:** 提升协作边车连接上限并修复单字段与空缺货同步 ([efb10dc](https://github.com/PolarisTime/Leo/commit/efb10dc879783114b72f06c6262de13542cd7867))
* **market:** 兼容我的钢铁网缺时间与变体标题文章抓取与解析 ([069e2f8](https://github.com/PolarisTime/Leo/commit/069e2f89dbb30d02a5227bea18d338b3f6e781c9))
* **market:** 合并内置与表内品牌值映射、补齐默认品牌种子并对齐Mysteel日历口径 ([1aabdf9](https://github.com/PolarisTime/Leo/commit/1aabdf9deaa268e2e378ed8ca0880380cb15f104))


### Features

* **market:** 完善供应商最低价过滤规则、同价列表、三态缺货与跨品类基价规则 ([a1cb78e](https://github.com/PolarisTime/Leo/commit/a1cb78e29b2b71faaa07fe5d1fe37aec4648fd39))
* **market:** 我的钢铁网行情抓取升级为四层防线（列表脱敏、内容验真、定时自愈与链接直导） ([ccb945d](https://github.com/PolarisTime/Leo/commit/ccb945de27fa4d39108cdbf7995bf00a8256a0f6))
* **quotation:** 报单比价支持已开货吨数标记及全链路协作持久化 ([7daaebc](https://github.com/PolarisTime/Leo/commit/7daaebcb4921043058caafe8fc391919eae1ba50))
* **quotation:** 锁定单据固化运费快照并补齐排序锁态校验 ([dcf965c](https://github.com/PolarisTime/Leo/commit/dcf965c419e5291ffb68f03b6d3737d9f75a486c))

## [19.7.1](https://github.com/PolarisTime/Leo/compare/v19.7.0...v19.7.1) (2026-12-25)


### Bug Fixes

* **audit:** 过滤高频偏好与编辑锁噪声日志、加固报单锁校验并补齐中文操作日志 ([a04495d](https://github.com/PolarisTime/Leo/commit/a04495dfbd34aa11ec250e5c81e0abc5da7c864f))
* **collab:** 加固协作边车锁校验、基线同步、增量恢复、连接池安全停机与生产密钥校验 ([f9b305f](https://github.com/PolarisTime/Leo/commit/f9b305fcc306817b279027905fd71e0e2096edfe))
* **inventory,finance:** 修复库存回填咨询锁自死锁、防反审核负库存与收付款死锁并重建财务索引 ([0233bf0](https://github.com/PolarisTime/Leo/commit/0233bf0559154e6756d8d121060ad35c655a7d1e))
* **market:** 使用AtomicLong替代volatile自增以通过SpotBugs检查 ([9d96d11](https://github.com/PolarisTime/Leo/commit/9d96d113f8ffbf0e6e6dc800551b5ff50678f387))
* **security:** 修复密码日志明文脱敏、补齐反审核与全局搜索RBAC守卫及幂等版本头 ([984a00d](https://github.com/PolarisTime/Leo/commit/984a00d827694362289039a3663bae4c381fce5b))
* **trade:** 统一购销与物流附加费用总额公式、补齐单价权限与采购状态码 ([d227037](https://github.com/PolarisTime/Leo/commit/d227037b687399d44e6005b03bcef944ac2df9d1))


### Performance Improvements

* **market,master,print:** 优化行情同步解析批写、商品导入防毒化、项目缓存及打印性能 ([84a105a](https://github.com/PolarisTime/Leo/commit/84a105ab33362ef5bb7a3ebf7f652558eaae4a40))

# [19.7.0](https://github.com/PolarisTime/Leo/compare/v19.6.0...v19.7.0) (2026-12-01)


### Features

* **finance:** 支持项目级系统启用前期初往来登记及下游财务联动 ([d87c0ee](https://github.com/PolarisTime/Leo/commit/d87c0eeaa662a71ac044e34e0c5d6d74729afb52))
* **supplier-price:** 新增已有报价供应商聚合查询接口 ([3c18905](https://github.com/PolarisTime/Leo/commit/3c189056ac7423fcf8908f28b6496e0537c222cb))

# [19.6.0](https://github.com/PolarisTime/Leo/compare/v19.5.1...v19.6.0) (2026-11-24)


### Features

* **market:** 补齐报单比价与供应商价格表核心能力并加固实时协作 ([c431aeb](https://github.com/PolarisTime/Leo/commit/c431aeb6b43c770b7b72ddb15a0bc90b7dc1c10d))

## [19.5.1](https://github.com/PolarisTime/Leo/compare/v19.5.0...v19.5.1) (2026-11-20)


### Bug Fixes

* **print:** A5 项目名称改回左对齐 ([7cf98b3](https://github.com/PolarisTime/Leo/commit/7cf98b32c5ddcf2b503d4a0cfbf572c5c7fb8f77))

# [19.5.0](https://github.com/PolarisTime/Leo/compare/v19.4.1...v19.5.0) (2026-11-20)


### Bug Fixes

* **print:** 回退 A5 公司名称行上移，仅保留项目名称行上移 0.5cm ([7681caa](https://github.com/PolarisTime/Leo/commit/7681caa97cdac4454cf2e87d9509163e3981edd8))


### Features

* **print:** A5 项目名称改为两行基准 + 水平居中 ([a898b10](https://github.com/PolarisTime/Leo/commit/a898b107c4e896e0ee68db5f07a4311fb07126d9))

## [19.4.1](https://github.com/PolarisTime/Leo/compare/v19.4.0...v19.4.1) (2026-11-20)


### Bug Fixes

* **print:** A5 套打公司名称行与项目名称行整体上移 0.5cm ([e216620](https://github.com/PolarisTime/Leo/commit/e216620fc8059bdf6d0a3c2ba75694fc8a404e1c))

# [19.4.0](https://github.com/PolarisTime/Leo/compare/v19.3.0...v19.4.0) (2026-11-19)


### Bug Fixes

* **print:** A5 套打超长项目名称折行显示 ([4d522ed](https://github.com/PolarisTime/Leo/commit/4d522ed595c70083330dfb23452fd219c7effc82))


### Features

* **project:** 指定品牌合并到允许品牌（默认取允许品牌） ([9df56cb](https://github.com/PolarisTime/Leo/commit/9df56cb8fb7f78993e3f627f6f4c64ecba1fc6bf))

# [19.3.0](https://github.com/PolarisTime/Leo/compare/v19.2.1...v19.3.0) (2026-11-17)


### Bug Fixes

* **market:** Mysteel 登录占位页给出业务错误，并支持配置登录 Cookie ([18c0342](https://github.com/PolarisTime/Leo/commit/18c0342780ac5a9c95f5b0292080e275d102bac1))
* **market:** Mysteel 行情改为本机直连，移除 139 跳板机抓取 ([49f2557](https://github.com/PolarisTime/Leo/commit/49f255774581b09d73382dd1f0aeae53c565f58e))


### Features

* **market:** Mysteel Cookie 失效时自动登录并重试 ([9e0d31a](https://github.com/PolarisTime/Leo/commit/9e0d31a6db9d2a4216a4977838ba15f401a8a9d6))
* **print:** A5 套打模板的单据号改为展示号 ([c4bad26](https://github.com/PolarisTime/Leo/commit/c4bad26a5b5909f23b2e0c8c6886ea3c6a01292f))

## [19.2.1](https://github.com/PolarisTime/Leo/compare/v19.2.0...v19.2.1) (2026-11-16)


### Bug Fixes

* **quotation:** 新建比价配置补齐遗留非空列 ([cd3d1e9](https://github.com/PolarisTime/Leo/commit/cd3d1e9b7cd54d1cbe9baa39b04551243a86328e))

# [19.2.0](https://github.com/PolarisTime/Leo/compare/v19.1.0...v19.2.0) (2026-11-16)


### Bug Fixes

* **print:** 恢复销售订单 A4 原版抬头布局 ([57b2ffe](https://github.com/PolarisTime/Leo/commit/57b2ffe27fd0916245b096f25320b2c1290ed879))
* **quotation:** 报价单品牌校验与快照改读项目资料允许品牌 ([ebc36b6](https://github.com/PolarisTime/Leo/commit/ebc36b67bc05586b51f21a4f7d1d37d56e8d0a3f))
* **user-settings:** 清理用户设置里落在未来的 clientUpdatedAt ([5ae011b](https://github.com/PolarisTime/Leo/commit/5ae011bbdcb8412aa8ee75f485e8e6b175e854ca))


### Features

* **quotation:** 报单比价配置归并到项目资料，比价配置只保留运费 ([0dd646e](https://github.com/PolarisTime/Leo/commit/0dd646e57be92838feb1d4f70af6ab1291a6869f))
* **sales-order:** 增加 8 位展示编号并支持按编号检索 ([0e0bc82](https://github.com/PolarisTime/Leo/commit/0e0bc828ee20c581652bbe09d7ec661199ab1b75))

# [19.1.0](https://github.com/PolarisTime/Leo/compare/v19.0.0...v19.1.0) (2026-11-15)


### Features

* **collab:** 边车支持报单比价房间（quote-sheet）与 ton/备注物化 ([75c5684](https://github.com/PolarisTime/Leo/commit/75c5684ef3aecde66d904ad9a5e5f3d494189692))
* **supplier-price:** lowest-quotes 返回供应商简称 ([deeadcb](https://github.com/PolarisTime/Leo/commit/deeadcbecf0f36a39d9be87ddb1afa4ddffd8ae4))

# [19.0.0](https://github.com/PolarisTime/Leo/compare/v18.2.1...v19.0.0) (2026-11-15)


* feat(api)!: 状态枚举中文 label 全量迁移为稳定英文 code ([365e3a8](https://github.com/PolarisTime/Leo/commit/365e3a804d3e79a22142d9385f4b22a877f5ef53))
* feat(api)!: 统一 v2.0 返回体契约、资源化导出端点并移除旧接口 ([0386c20](https://github.com/PolarisTime/Leo/commit/0386c2049448fd976f71a9dc0ec5f655fcc70382))
* refactor(price-compare)!: 报单比价与采购订单彻底解耦 ([658f90a](https://github.com/PolarisTime/Leo/commit/658f90a030048c5b541e7fcc4de3bab445a76f3f))


### Bug Fixes

* **api:** 为全部 Long 查询参数补 @Positive 并加契约测试（审计 P2 [#12](https://github.com/PolarisTime/Leo/issues/12)） ([504c025](https://github.com/PolarisTime/Leo/commit/504c025a17eba9fce05a25ca4b9d3f9702c01741))
* **api:** 打印预览启用排序白名单并补资金流水查询参数校验 ([8b05ddb](https://github.com/PolarisTime/Leo/commit/8b05ddb716f41c46283dd1fb6673265a4a9697cd))
* **api:** 移除状态迁移后未使用的 List import ([7dba0a7](https://github.com/PolarisTime/Leo/commit/7dba0a7b019d9113d696fc7db806179cdf27b818))
* **api:** 统一打印输出 null 策略并锁定动态字段契约 ([4610c4f](https://github.com/PolarisTime/Leo/commit/4610c4f6bd7a35f6e6e8b0cfe1cccf1c8ab6e1ca))
* **api:** 统一提货清单预览路径并修正版本前缀注释 ([e1b0d01](https://github.com/PolarisTime/Leo/commit/e1b0d01ebb1bf238866538b8bb77ef9e466eda56))
* **collab:** 修复物化写审计表因 cellKey 含 NUL 导致整事务回滚 ([5bf4a03](https://github.com/PolarisTime/Leo/commit/5bf4a0358bbff21684069a07931dfd3e167a15b6))
* **supplier-price:** 修复供应商价格表保存必现 409（版本号与条目替换） ([7e48af2](https://github.com/PolarisTime/Leo/commit/7e48af24b01b5086bde3cc91a5350e738974ad23))


### Features

* **account:** 新增界面设置跨设备同步接口 ([82fa459](https://github.com/PolarisTime/Leo/commit/82fa4590fc53ce9e7d43717153b7f54004499a8d))
* **api:** 请求体雪花 ID 统一只接受字符串并新增状态 code/label 映射层 ([f20b12a](https://github.com/PolarisTime/Leo/commit/f20b12a8a5ff919d46cdf9ebfb51c8c95651747a))
* **api:** 资金流水改为标准分页并新增独立汇总端点 ([badd37c](https://github.com/PolarisTime/Leo/commit/badd37cb58ce078c5a26c23fae7f9ece92420cc2))
* **collab:** 供应商价格表实时协作：V218 协作表 + 房间票据接口 ([490d1d2](https://github.com/PolarisTime/Leo/commit/490d1d2d8ff495b5d6169b8d325838375542f18a))
* **collab:** 报单比价协作房间票据 + 票据能力上提到公共包 ([a9801b2](https://github.com/PolarisTime/Leo/commit/a9801b2c7e664fb2f757c30ae96689735a9ee171))
* **collab:** 新增供应商价格表实时协作边车 ([c09bb3a](https://github.com/PolarisTime/Leo/commit/c09bb3a06a7f826e25bdb6933fc30c926db23d01))
* **print:** 打印模板只给采购/销售/物流保留多套, 其余单据停用非默认模板 ([a16988a](https://github.com/PolarisTime/Leo/commit/a16988a32090fbed613af38f965f3cb819652102))
* **supplier-price:** 条目级改价时间 + 报单比价保存不再清空历史现货价 ([045e415](https://github.com/PolarisTime/Leo/commit/045e41517dbf4378930d48055918949e97b5a2cd))


### BREAKING CHANGES

* status/result_status 对外与数据库值改为英文 code（NORMAL/DRAFT/AUDITED/PURCHASE_COMPLETED/SALES_COMPLETED/DELIVERY_VERIFICATION/QUOTING/SUCCESS/FAILED 等），中文 label 仅保留在 DocumentStatus 兼容映射与展示层。
* 删除 /attachments/upload、/cash-ledger/export、/module-exports、/material-exports、/attachment-manifest-exports、/sales-orders/{id}/xlsx-exports、/account/preferences；actuator/springdoc/error 迁到 /api/v2.0/*；Java 类名去掉 V2 前缀。
* 报价单接口不再返回 purchased/purchaseOrderId/purchaseOrderNo/purchaseOrderItemId/purchaseOrderLinks，吨位汇总端点下线。

## [18.2.1](https://github.com/PolarisTime/Leo/compare/v18.2.0...v18.2.1) (2026-11-09)


### Bug Fixes

* **print:** A5 附加费用金额加宽右对齐，避免「元」被换行 ([03a567d](https://github.com/PolarisTime/Leo/commit/03a567d18b3544821d6b69cf31a9ee071dc59eb1))

# [18.2.0](https://github.com/PolarisTime/Leo/compare/v18.1.2...v18.2.0) (2026-11-09)


### Features

* **print:** A5 销售单套打把附加费用打印到明细后的空行 ([718370d](https://github.com/PolarisTime/Leo/commit/718370d03ca2a0fddb67d28568d5667a3781df69))

## [18.1.2](https://github.com/PolarisTime/Leo/compare/v18.1.1...v18.1.2) (2026-11-04)


### Bug Fixes

* **freight-statement:** 列表响应补齐来源物流单运费，修复明细单价与金额显示 0 ([594a7d4](https://github.com/PolarisTime/Leo/commit/594a7d42e3a657f031dc4d81e9fd133ad64e94c7))

## [18.1.1](https://github.com/PolarisTime/Leo/compare/v18.1.0...v18.1.1) (2026-11-04)


### Bug Fixes

* **logistics:** 修复历史物流单重量口径并为对账单重算合计（V213） ([42cc868](https://github.com/PolarisTime/Leo/commit/42cc8688d3f36eea9b9744007ff946619ef66e05))
* **logistics:** 物流单重量改取来源实际重量并按件数分摊 ([3d6088b](https://github.com/PolarisTime/Leo/commit/3d6088b00f2c8002e6041c878916790231fe3ccc))

# [18.1.0](https://github.com/PolarisTime/Leo/compare/v18.0.0...v18.1.0) (2026-11-03)


### Features

* **supplier:** 新增供应商品牌规格配置存储与整集替换接口 ([3b92866](https://github.com/PolarisTime/Leo/commit/3b92866ebd22d93a1c40efe78ba25791f5f2ba85))

# [18.0.0](https://github.com/PolarisTime/Leo/compare/v17.7.0...v18.0.0) (2026-11-03)


* refactor(api)!: 清理剩余兼容代码（物流候选死字段、版本开关收敛、旧调用方构造器标记） ([2ef5583](https://github.com/PolarisTime/Leo/commit/2ef558360725a27b30748c674e940fe7c20512a5))
* refactor(api)!: 退役资源版本前置条件的 If-Match 兼容别名 ([cbde8bc](https://github.com/PolarisTime/Leo/commit/cbde8bc835a9960ef736870deddd79a636e5f6ef))


### Bug Fixes

* **cache:** 修复主数据缓存失效被二次延后而静默丢失 ([2456813](https://github.com/PolarisTime/Leo/commit/245681319e8c265a42a786b60bd441a5d3be4c8a))
* **print:** 修复客户对账单打印明细 500（明细表无 deleted_flag） ([07e843f](https://github.com/PolarisTime/Leo/commit/07e843f5650aecad0292cd2019cf03de6e6857e1))
* **print:** 修正打印配置引用已删除/改名的列（采购订单/收款/付款） ([b143f5f](https://github.com/PolarisTime/Leo/commit/b143f5fd30d320d58ca1a9f8f5764ab8b579ec25))
* **print:** 客户对账单合计行与页脚对齐参考 PDF 样式 ([b38e44d](https://github.com/PolarisTime/Leo/commit/b38e44dbc08e85da64dbd974b4a81ac19e3b6c93))
* **print:** 客户对账单序号/进货日期/备注按单据合并 ([f7ae04d](https://github.com/PolarisTime/Leo/commit/f7ae04de73e6934a7f9c0c79630208d5dc3d7403))
* **print:** 客户对账单抬头区按表格列边界对齐 ([a837894](https://github.com/PolarisTime/Leo/commit/a83789458668a8197cb5f825144a5d0ef1b8eef6))
* **print:** 客户对账单按实际内容收紧列宽 ([950f907](https://github.com/PolarisTime/Leo/commit/950f9075a27eb52ba54c9305b4a388793f91e275))


### Features

* **print:** print-runtime 显式声明 printable，并与模板清单做一致性门禁 ([3263a16](https://github.com/PolarisTime/Leo/commit/3263a160b97d271f63d1e20ba072eed2fd404a14))
* **print:** 客户对账单按参考格式重做为一张连续表 ([c5baf9c](https://github.com/PolarisTime/Leo/commit/c5baf9cfca154c2f9b6aa344c75ade9731003345))
* **print:** 客户对账单支持合并单元格与底部累计信息块 ([7f5db43](https://github.com/PolarisTime/Leo/commit/7f5db43a5dd5a9ee581be1826ef5861164328302))
* **print:** 客户对账单改为 A4 竖版并合并备注列 ([5af1cf9](https://github.com/PolarisTime/Leo/commit/5af1cf97a85537ea13ff4f71769199a412cd9669))
* **print:** 客户对账单放大正文字号到 8.5 ([cdb5ad8](https://github.com/PolarisTime/Leo/commit/cdb5ad8eb6da0551abe8a98f19971d71ab92ae52))
* **print:** 客户对账单调整行高字号并让单元格文字垂直居中 ([d07e9db](https://github.com/PolarisTime/Leo/commit/d07e9dbd7035eec4f1ba869a49e27302a75d293d))
* **print:** 客户对账单进货日期只显示月日 ([0aeacd8](https://github.com/PolarisTime/Leo/commit/0aeacd8ad8bcdd3e2978b1910d98218cf7824c4f))
* **print:** 物流对账单分组头压成一行 ([fa8d44b](https://github.com/PolarisTime/Leo/commit/fa8d44b52fae8938665598bc4a0a2f61d91e4234))
* **print:** 补齐销售退货/付款/收款默认 PDF 模板 ([4eddbe5](https://github.com/PolarisTime/Leo/commit/4eddbe532955dc73981e8d83722488b886ebeb45))


### BREAKING CHANGES

* 物流对账单候选接口不再返回 customerName / projectName 字段。
* 写接口不再接受 If-Match 作为资源版本前置条件。只传该头的请求
会按缺少版本前置条件处理（强制模块返回 428），调用方需改用 X-Resource-Version。

# [17.7.0](https://github.com/PolarisTime/Leo/compare/v17.6.0...v17.7.0) (2026-11-02)


### Features

* **print:** 物流对账单打印模板把单号上提到客户行并优化换页 ([8396a55](https://github.com/PolarisTime/Leo/commit/8396a55f3ee81ae8afbf27e27e66edc73d09f87b))

# [17.6.0](https://github.com/PolarisTime/Leo/compare/v17.5.0...v17.6.0) (2026-11-02)


### Features

* **print:** 物流对账单打印模板同步卡片分组布局并补来源单据日期 ([b1d7475](https://github.com/PolarisTime/Leo/commit/b1d7475b268a5567053e13b524ce43d31aa8e33c))

# [17.5.0](https://github.com/PolarisTime/Leo/compare/v17.4.0...v17.5.0) (2026-11-02)


### Features

* **statement:** 物流对账单明细持久化来源物流单日期并回填历史 ([191116b](https://github.com/PolarisTime/Leo/commit/191116b0004c0284ec76b37b72de8bf1c0007474))

# [17.4.0](https://github.com/PolarisTime/Leo/compare/v17.3.0...v17.4.0) (2026-11-01)


### Bug Fixes

* **finance:** 修复付款单孤立列导致的创建/筛选 500，补齐物流对账单关联单号 ([1b0fcb1](https://github.com/PolarisTime/Leo/commit/1b0fcb19942b8860e306e13ed178081590c19451))
* **leo:** 收敛库存互斥、采购收满口径与状态写契约 ([5651dd8](https://github.com/PolarisTime/Leo/commit/5651dd83ac093905c538bf811825e539345177e7))
* **purchase,sales:** 补齐导入来源的生命周期守卫与并发锁 ([b361a68](https://github.com/PolarisTime/Leo/commit/b361a68cf0b411160fae67c69712bab4359e8ac5))
* **sales:** 销售退货保存前锁定来源出库明细 ([c255c87](https://github.com/PolarisTime/Leo/commit/c255c87f51aa05de85960b17619d5d06cec45be2))


### Features

* **db:** 清理 deprecated 列（V207/V208）并下线台账调整写端点 ([fac03fd](https://github.com/PolarisTime/Leo/commit/fac03fd53a861ffb09fc54f5f766e32685461cdd))
* **inventory:** 库存余额重建/对账接入 REST 端点，清理零引用死符号 ([4ff265a](https://github.com/PolarisTime/Leo/commit/4ff265a2ba529ee240a79dadc091677d20ea5ad1))
* **leo:** 付款单/收款单接入资源版本前置条件 ([5d94970](https://github.com/PolarisTime/Leo/commit/5d94970f6553df6a8bc1510fc15adc557b9a0e7c))
* **leo:** 修正 REST 语义、雪花 ID 入站与并发冲突契约 ([f7caa1f](https://github.com/PolarisTime/Leo/commit/f7caa1f68575c34bceb93306db33b427c60d06ab))
* **leo:** 补齐写接口幂等键与资金导出边界，订单更新强制版本前置条件 ([1aeba5c](https://github.com/PolarisTime/Leo/commit/1aeba5c5c5a8cb20aa0c7f9382687aa90f0dfee0))
* **purchase,search:** 采购入库强制单一来源订单，单据流关系边带引用数量 ([a7a0ffa](https://github.com/PolarisTime/Leo/commit/a7a0ffa78bd582e984828d8ad11db778806318cf))
* **sales:** 新增项目销售汇总只读端点 ([66487a6](https://github.com/PolarisTime/Leo/commit/66487a6fe024ba10299d86323101c9afbf0283b2))

# [17.3.0](https://github.com/PolarisTime/Leo/compare/v17.2.0...v17.3.0) (2026-10-31)


### Features

* **logging:** 生产主日志改为按天滚动（backend.log + backend.<日期>.log） ([6567bfb](https://github.com/PolarisTime/Leo/commit/6567bfb158a8e462f55243a6b42f05ce9f3df849))

# [17.2.0](https://github.com/PolarisTime/Leo/compare/v17.1.0...v17.2.0) (2026-10-31)


### Bug Fixes

* **material:** 商品启停功能修复两处架构门禁违规 ([c65c15a](https://github.com/PolarisTime/Leo/commit/c65c15af6ae68e34610bcf8e57a71b8bad3e15d8))
* **material:** 材质字典只取实体商品，过滤掉费用类 ([edde48c](https://github.com/PolarisTime/Leo/commit/edde48cd6d6b09107f006b52eb5e113093306363))
* **purchase:** 已删除的采购入库单不再阻止采购订单修改 ([0ea9a7f](https://github.com/PolarisTime/Leo/commit/0ea9a7f382279689b848a4cfa95c8baf4bf89ec3))
* **sales:** 软删除下游单据时解绑来源引用，不再锁死上游明细 ([96e3b46](https://github.com/PolarisTime/Leo/commit/96e3b466f7d491e9eae49735e21ed73df0a5ddac))


### Features

* **market:** 定尺加价主数据驱动打印规格与材料长度校验 ([3a9333b](https://github.com/PolarisTime/Leo/commit/3a9333b9edb568fe16940d756c562107149133ba))
* **material:** 商品资料支持启用/禁用，选商品类查询只返回启用商品 ([a245c0c](https://github.com/PolarisTime/Leo/commit/a245c0cf738ebbf0dd184fe9946855a0e642fe95))

# [17.1.0](https://github.com/PolarisTime/Leo/compare/v17.0.0...v17.1.0) (2026-10-29)


### Features

* **finance:** 收款/付款单返回资金账户名称快照 ([ba52328](https://github.com/PolarisTime/Leo/commit/ba52328e57228fb1207f08f433d604e74847d645))

# [17.0.0](https://github.com/PolarisTime/Leo/compare/v16.1.0...v17.0.0) (2026-10-28)


* feat(version)!: /version 改为登录可见并始终返回提交哈希 ([a327400](https://github.com/PolarisTime/Leo/commit/a3274007a77647ea6e8498ee12b34e8ca9c479df))


### Bug Fixes

* **ci:** 修掉 spotbugs 误判，恢复 backend-ci / backend-release ([a286b06](https://github.com/PolarisTime/Leo/commit/a286b0675dcb12f040c1dca93d9072b85f572554))


### Features

* **market:** 增加年度交易日日历，节假日自动显示休市、调休上班日算交易日 ([6a3afee](https://github.com/PolarisTime/Leo/commit/6a3afee6b0ea6dbebfa8ae0c0e9cecfaf59c16bc))
* **operation-log:** 审计日志补齐耗时/状态码/UA/错误与脱敏请求体，并去噪去重 ([1a16925](https://github.com/PolarisTime/Leo/commit/1a169254777a9a129c80cf7564362b3ecda87ec5))
* **supplier-price:** 新增供应商品牌基价加价规则表与接口 ([c79c12a](https://github.com/PolarisTime/Leo/commit/c79c12a37fdb9cd2a419f8278bb057f25a338da6))


### BREAKING CHANGES

* GET /api/v2/version 不再允许匿名访问，未携带 token 的调用会返回 401；
返回体 gitCommit 恢复为短哈希（不再受 expose-commit-hash 控制）。

# [16.1.0](https://github.com/PolarisTime/Leo/compare/v16.0.0...v16.1.0) (2026-10-26)


### Features

* **master-data:** 业务单据响应补充项目简称，供列表显示「简称（全称）」 ([6433f09](https://github.com/PolarisTime/Leo/commit/6433f09bcae37cc0170322bd765cd396f4eb990a))

# [16.0.0](https://github.com/PolarisTime/Leo/compare/v15.0.0...v16.0.0) (2026-10-26)


* feat(purchase-order)!: 下线「下游引用」标记与筛选，保留派生聚合 ([16190ce](https://github.com/PolarisTime/Leo/commit/16190ce872e3bd0d227c335242b8c98d5518233c))


### Bug Fixes

* **purchase-order:** 引用徽标与列表筛选对已删除入库口径不一致 ([e3bcdbc](https://github.com/PolarisTime/Leo/commit/e3bcdbc9681045a86e451795b9d6f8ba634efba1))


### BREAKING CHANGES

* 采购/销售订单响应不再返回 referencedBySalesOrder /
referencedByPurchaseInbound / referencedByFreightBill / referencedBySalesOutbound，
列表接口不再接受 referenced / referencedBy 查询参数。前后端需同批上线。

# [15.0.0](https://github.com/PolarisTime/Leo/compare/v14.0.2...v15.0.0) (2026-10-26)


* feat(master-data)!: 结算主体收敛到项目资料，下线客户默认结算主体 ([694592a](https://github.com/PolarisTime/Leo/commit/694592adffd44f81b8c9b92ae83a7a0a4884bbfe))
* feat(pricing)!: 休市取价改为「方向 + 交易日数」，送到日期基准同样生效 ([03dc92a](https://github.com/PolarisTime/Leo/commit/03dc92aecfea200f4e2f0f25d6b442329fc83167))


### Bug Fixes

* **market:** 供应商价格表改走 SupplierQuery 端口，修复架构边界违规 ([86c2bd7](https://github.com/PolarisTime/Leo/commit/86c2bd78c7aa8aa04a8c5e06d107aeaf5fa3fbb1))


### Features

* **freight-bill:** 销售订单候选支持 status 筛选 ([ed98bfa](https://github.com/PolarisTime/Leo/commit/ed98bfa87d6525beb396abc0efda9d85a889b0f8))
* **quote:** 报单比价品牌改为「项目资料优先 + 配置回退」并回填配置 project_id ([f911e9f](https://github.com/PolarisTime/Leo/commit/f911e9f0f958af5fb678a2a4d930825a3feceeed))
* **quote:** 现货价「抗震牌号代取」来源落库并可追溯 ([b442730](https://github.com/PolarisTime/Leo/commit/b4427301274005865077e5632380cef8d79a7018))
* **supplier-price:** 品牌价格表后端落地——一个品牌一张表、供应商做列 ([88a5167](https://github.com/PolarisTime/Leo/commit/88a5167ebf6b3ce75508f4a1c17a130e823cc932))
* **supplier-price:** 补批量最低价接口，收口「取低价」唯一实现 ([678a079](https://github.com/PolarisTime/Leo/commit/678a079a43b65c4522f4747d56318eae6a93bc8e))


### BREAKING CHANGES

* 项目与取价解析接口移除 priceClosedDayPrevSettle / settlePrevOnClosed，
改为 priceClosedSettleDirection + priceClosedSettleDays；销售订单快照移除
priceClosedSettlePrev。前后端需同批上线，旧前端提交的旧字段会被忽略。
* 客户创建/更新接口不再接受 defaultSettlementCompanyId，
客户响应与客户下拉选项不再返回 defaultSettlementCompanyId/Name；
项目创建/更新缺失 settlementCompanyId 时由原先的客户默认回退改为 422。

## [14.0.2](https://github.com/PolarisTime/Leo/compare/v14.0.1...v14.0.2) (2026-10-21)


### Bug Fixes

* **quotation:** 删死常量、修关键字 LIKE 通配符泄漏、清不可达判空 ([3571f8f](https://github.com/PolarisTime/Leo/commit/3571f8fea683212f265ba712ba701c4aba8af99e))

## [14.0.1](https://github.com/PolarisTime/Leo/compare/v14.0.0...v14.0.1) (2026-10-20)


### Bug Fixes

* **test:** 补齐 QuoteVersionPostgresTest 缺失的采购范围端口替身 ([44409f8](https://github.com/PolarisTime/Leo/commit/44409f8f685340e86d011c1857ce4d91a0f7fdbf))

# [14.0.0](https://github.com/PolarisTime/Leo/compare/v13.2.2...v14.0.0) (2026-10-20)


* feat(quotation)!: 参与品牌必须落在项目资料的允许品牌范围内 ([bfff9dd](https://github.com/PolarisTime/Leo/commit/bfff9dd77918524609ae0ee8044e232dcbf6feb1))
* refactor(finance)!: 移除收款/付款的废弃兼容字段并收敛双列结构 ([eb9c985](https://github.com/PolarisTime/Leo/commit/eb9c985b596347a98b79dacd517dd97000d6e4a4))


### Bug Fixes

* **inventory:** 回填改为「只读扫描 + 逐批写事务」两阶段 ([1165098](https://github.com/PolarisTime/Leo/commit/1165098c0e0be0ced25800e07762038e1db4b5a3))
* **purchase-order:** 修复「已删除」筛选在 JPQL 路径失效并补商品搜索索引 ([ada3e84](https://github.com/PolarisTime/Leo/commit/ada3e84f10ff7d56f56cd2e4e38d1fee48854a10))
* **security:** /version 默认不再泄露提交哈希 ([c3bdaee](https://github.com/PolarisTime/Leo/commit/c3bdaeedfd7af0a81276981ffde3b96a82279acb))
* **specs:** 商品搜索字段常量改为不可变 List，修复 SpotBugs 阻断 ([8e5c6a0](https://github.com/PolarisTime/Leo/commit/8e5c6a098b564b8b24713f0558e4ad35244a5b0d))


### Features

* **api:** 采购/销售/物流单据支持按商品信息（品牌/材质/规格/长度）搜索 ([1789042](https://github.com/PolarisTime/Leo/commit/1789042caeb2e1935bf82ef42b8f24fb8cd0c1de))
* **security:** 生产环境 CORS 来源缺失即启动失败 ([77fd411](https://github.com/PolarisTime/Leo/commit/77fd41149e298cbe128c6f167227412022b892a6))


### Performance Improvements

* **inventory:** 库存回填改为分批短事务与会话级 try-lock ([0863e85](https://github.com/PolarisTime/Leo/commit/0863e85af92081356274dd99f530a0047d2571e0))


### BREAKING CHANGES

* 比价项目配置的保存接口现在会拒绝不在项目允许品牌范围内的品牌；
若某环境已有越界数据，需先调整项目允许品牌或清理比价品牌后再保存。

mvn clean test 3041 项全绿（0 失败 0 错误，127 跳过）。
* 删除 Payment.businessType 持久化列、
ReceiptAllocation.sourceStatementId 持久化列，以及 Receipt/Payment DTO 上
8 个 @Deprecated(forRemoval=false) 兼容访问器。外部若直接读取响应里的
sourceStatementId / businessType 字段需改用 sourceCustomerStatementId / counterpartyType。

先做数据核实再动手（P0 教训：不能凭「代码里标了 Deprecated」就删）：
- 生产库 master_prod_cutover_current_20260713_102500 扫描结果：
  fm_payment 0 行、fm_receipt_allocation 0 行；
- 开发库：fm_payment 3 行，business_type 与 counterparty_type 完全一致，无分歧。

改动：
1. Payment 实体删除 business_type 列，getCounterpartyType() 不再做 null 回退
   （原先 counterpartyType == null ? businessType : counterpartyType 的双列兜底已无意义）。
   保留 @Transient originalBusinessType —— 它是「变更前类型快照」，与已删列无关。
2. ReceiptAllocation 实体双列收敛为 source_customer_statement_id 单列，
   新增 V192 迁移：搬数据 → 旧列去 NOT NULL → 删旧列 → 新列补 NOT NULL。
3. 删除 8 个 forRemoval=false 兼容访问器，全部调用点（生产 60 处 + 测试）迁到新名。
4. 修正 4+4 处 JPQL 属性引用（payment.businessType / allocation.sourceStatementId）——
   这类引用编译期查不出、只在 Hibernate 启动时炸，已通过实跑启动验证。

过程中我自己引入并修正的两个回归（记录以免重犯）：
- 批量文本替换把辅助方法里两个不同 setter 合并成同一个，导致后者覆盖前者；
- 付款侧 sourceStatementId 是**真实业务字段**（供应商对账单），一度被误当成废弃别名替换，
  已回滚——「同名字段在不同实体上语义不同」是这类批量替换最危险的地方。

验证：mvn clean test 3011 项全绿（0 失败 0 错误，127 跳过与基线一致）；
后端实跑启动成功（Hibernate 校验 JPQL 通过）；接口回归确认收款单不再下发
废弃字段、新字段齐全。

## [13.2.2](https://github.com/PolarisTime/Leo/compare/v13.2.1...v13.2.2) (2026-10-19)


### Bug Fixes

* **market:** 取价地区与定尺加价响应补上审计时间字段 ([5ac1af7](https://github.com/PolarisTime/Leo/commit/5ac1af70f41a4c79feea535301ce66fbaba5dca9))
* **master:** 商品类别必须存在于分类主数据 ([f849a8d](https://github.com/PolarisTime/Leo/commit/f849a8d5fa7897840824ba8bbcd03209ae2f96f8))
* **master:** 基础资料请求字段补齐长度校验并修正车辆级联 ([d5a2a64](https://github.com/PolarisTime/Leo/commit/d5a2a642aa76654d80708248368721bf760b8a8e))
* **security:** 打印与打印预览补齐被打印模块的读取权限校验 ([014de4a](https://github.com/PolarisTime/Leo/commit/014de4a8c7018d11d47cd0e43d02f5f0eac57830))
* **validation:** 请求体关联 ID 统一校验为正整数 ([4b8d976](https://github.com/PolarisTime/Leo/commit/4b8d97697fa8708c06759386030531306952e18b))


### Performance Improvements

* **sales:** 销售订单下游关联筛选改写为显式关联并补索引 ([2e38360](https://github.com/PolarisTime/Leo/commit/2e3836036b4dcc9d2c2e36e326671101cb9e11b6))

## [13.2.1](https://github.com/PolarisTime/Leo/compare/v13.2.0...v13.2.1) (2026-10-17)


### Bug Fixes

* **project:** 取价数据源与地区缺省值显式落库, 不再写 null ([261a820](https://github.com/PolarisTime/Leo/commit/261a820b82ae1a387378ab974b0e17f475d86175))

# [13.2.0](https://github.com/PolarisTime/Leo/compare/v13.1.0...v13.2.0) (2026-10-16)


### Features

* **quotation:** 吨位接口暴露真实已开货与已开完标记 ([783bcc3](https://github.com/PolarisTime/Leo/commit/783bcc3e9c8edfb1890eb16bf0cd4807221b25e0))

# [13.1.0](https://github.com/PolarisTime/Leo/compare/v13.0.0...v13.1.0) (2026-10-15)


### Bug Fixes

* **arch:** 状态写入收敛到 CrudStatusGuard, 值映射契约下沉 master.api ([30252c9](https://github.com/PolarisTime/Leo/commit/30252c9a27ae3230abc3d985654acc0439bd1d44))
* **build:** 版本信息里的「编译时间」改为构建期真实注入, 修线上显示 1980 年 ([f213e1f](https://github.com/PolarisTime/Leo/commit/f213e1f323bd6d6891d5a4011cdf65d897ced28c))


### Features

* **length-premium:** 定尺加价规则下沉到数据库并接入行情匹配 ([928ff8e](https://github.com/PolarisTime/Leo/commit/928ff8ea575c5aa836f781e360b3dc8152baec9c))
* **quote-region:** 取价地区清单下沉到数据库并接入行情匹配 ([ae2bde5](https://github.com/PolarisTime/Leo/commit/ae2bde595df86713b2a2b16d9114656d35253bdb))
* **value-alias:** 补齐值映射维护端点并恢复对账单开关配置来源 ([cc22f3c](https://github.com/PolarisTime/Leo/commit/cc22f3c57437c15176376c19dde7ef235c3353de))

# [13.0.0](https://github.com/PolarisTime/Leo/compare/v12.6.2...v13.0.0) (2026-10-14)


* fix(quotation)!: 吨位汇总改按「本次在该明细行开出的吨位」计, 修掉多行关联重复吃额度 ([6fac19e](https://github.com/PolarisTime/Leo/commit/6fac19e94edf29c7eac0ee45891154e67d232dc2))


### Bug Fixes

* **attachment:** S3 直传校验失败时记录 errorCode 与 requestId ([bf15e58](https://github.com/PolarisTime/Leo/commit/bf15e58648c24592be5886f1f639e2c0f4a33a51))
* **attachment:** 修复附件 fileSize 序列化导致的列表加载失败 ([4774eb0](https://github.com/PolarisTime/Leo/commit/4774eb0578b3702fa57862aa09ba5860ecb29920))
* **common:** 明细行顺序可持久化 —— 读路径按 line_no 排序, 并修费用行换位撞唯一键 ([3bd28db](https://github.com/PolarisTime/Leo/commit/3bd28dbb0feadd3d3355ce5bdaec483565b85c4f))
* **display:** 用户可见日期统一为 X年X月X日（月/日补零） ([39f7fa5](https://github.com/PolarisTime/Leo/commit/39f7fa539491588b7fd8c030f332d7a004720e26))
* **market:** 覆盖矩阵与取价日历的「有行情」改以行情明细为准 ([e991d91](https://github.com/PolarisTime/Leo/commit/e991d9177bc1831e947ced19887496eb0a84996c))
* **pricing:** 报单日基准逐日顺延且行情未发布时不再报错 ([38c443d](https://github.com/PolarisTime/Leo/commit/38c443dd4ef67d0ab82e587ea4222301eeb2734c))
* **quotation:** 关联口径区分未携带与空数组, 汇总合并回单条 SQL 单快照 ([8c918fa](https://github.com/PolarisTime/Leo/commit/8c918fa457bbc4b1620734c07dbda9656c3e6e07))
* **quotation:** 分配口径改为「允许欠额、只拦超发」, 并补单条订货量上限 ([d57e875](https://github.com/PolarisTime/Leo/commit/d57e8759ca98809ce28590314ab5c6955f226fc1))
* **quotation:** 报价单行关联采购订单明细行补齐分配校验, 不再静默丢弃 ([3871f65](https://github.com/PolarisTime/Leo/commit/3871f651f1b99c17ab8b3410bc9e611035bfb2cf))


### Features

* **attachment:** 支持 STS 临时凭证、可关闭 chunked 编码与预签名 content-type 覆盖 ([0edf4c4](https://github.com/PolarisTime/Leo/commit/0edf4c4f5feabfa64d4c9f977b731893447080bd))
* **logistics:** 物流单支持按固定运费结算(新增结算方式, 422 校验) ([e8360a3](https://github.com/PolarisTime/Leo/commit/e8360a32daa2d0ef4b2b65891cf1cfa488b87e1e))
* **quotation:** 报价单行支持关联多张采购订单明细行, 并记录本次开出吨位 ([150b2a9](https://github.com/PolarisTime/Leo/commit/150b2a9558496b14710d26f7eed4b5b9d2442397))


### Performance Improvements

* **persistence:** 详情抓取图与关键字索引谓词修正 ([253c8a3](https://github.com/PolarisTime/Leo/commit/253c8a3970cadfa7b4193e87c4d5d6a52ff10aa6))


### BREAKING CHANGES

* 同一采购订单明细行的已开/剩余吨位在多行关联场景下按分配量计算, 结果与旧口径不同。

原实现一行挂多张明细行时把**整行吨位**对每张各计一次: 一行 130 吨拆到两张明细行
(60 + 70), 两张都记 130 ⇒ 两张明细行的"其他已开"各虚增 130、剩余额度被吃两次。
这与行业口径不符 —— SAP 分配表与 Oracle firm allocation 都区分"计划量"与"分配量",
聚合必须用分配量; 也违背桥接表的分配对账不变量 Σ(分配量) == 源单量。

修改:
- 汇总拆成两条独立 JPQL 后相加, 不再用一条带 or 的联表查询:
  · sumAllocatedTonByPurchaseOrderItemIds: 有明细行关联时按 link.allocated_ton 计入各自那一行
  · sumLegacyTonByPurchaseOrderItemIds: 没有关联行的历史数据仍按旧单值列 + 整行吨位
  两段各自走 purchase_order_item_id 索引(or 联表会让 PostgreSQL 无法分别用索引)
- 集成测试断言改为 60 / 70, 并新增"Σ分配量 == 报单吨位"对账断言

验证: 后端 118 项相关测试通过(含 2 项真实库集成测试)。

## [12.6.2](https://github.com/PolarisTime/Leo/compare/v12.6.1...v12.6.2) (2026-10-13)


### Bug Fixes

* **logistics:** 物流单选择销售订单候选响应补回报单日期 ([8f965d0](https://github.com/PolarisTime/Leo/commit/8f965d042022d2e1a74000af1df765b6feb79f42))

## [12.6.1](https://github.com/PolarisTime/Leo/compare/v12.6.0...v12.6.1) (2026-10-13)


### Bug Fixes

* **sales-order:** 列表响应不得清空报单日期 ([1feaa03](https://github.com/PolarisTime/Leo/commit/1feaa031ddf2dee348d52129c37f8757140ab22e))

# [12.6.0](https://github.com/PolarisTime/Leo/compare/v12.5.0...v12.6.0) (2026-10-12)


### Features

* **pricing:** 项目取价基准支持按送货/报单日期自动解析取价日与时段 ([973d2ac](https://github.com/PolarisTime/Leo/commit/973d2ac47b4153699bc8beca614c54ad4c99f421))
* **sales-order:** 销售订单新增报单日期以支撑报单日基准取价 ([6a31beb](https://github.com/PolarisTime/Leo/commit/6a31bebbc035693754cbfe98fceeae6179c7ad4c))

# [12.5.0](https://github.com/PolarisTime/Leo/compare/v12.4.2...v12.5.0) (2026-10-12)


### Bug Fixes

* **market:** 行情日历按数据源过滤时未选地区返回空集 ([01a9733](https://github.com/PolarisTime/Leo/commit/01a9733618d16aa808f58ec680ff941041686377))


### Features

* **market:** 行情日历标记休市日, 节假日不再被当成缺失 ([0a5453a](https://github.com/PolarisTime/Leo/commit/0a5453a307f9e38b14a29880ed2ffcf7d6e698aa))
* **project:** 项目资料新增允许品牌与允许材质 ([70db4ce](https://github.com/PolarisTime/Leo/commit/70db4ce649125963bcc31e07d432274c5b739e16))
* **project:** 项目采购范围支持配置处理方式并在销售订单保存时强制 ([83e77ee](https://github.com/PolarisTime/Leo/commit/83e77ee4df72325e6c4a591d03c11260ae3a6f3b))

## [12.4.2](https://github.com/PolarisTime/Leo/compare/v12.4.1...v12.4.2) (2026-10-10)


### Bug Fixes

* **purchase:** 未过磅不出实际货值/差额, 差额改按已过磅行逐行结算 ([d90b0cc](https://github.com/PolarisTime/Leo/commit/d90b0cc551fbfccc403bb1d6a69ee4d83351d86f))

## [12.4.1](https://github.com/PolarisTime/Leo/compare/v12.4.0...v12.4.1) (2026-10-10)


### Bug Fixes

* **purchase:** 强制结单留痕仅在结单后输出, 修复旧前端列表解析失败 ([28813fc](https://github.com/PolarisTime/Leo/commit/28813fceda5bb6189e0a5ca375b3c0a4e0dfa1f8))

# [12.4.0](https://github.com/PolarisTime/Leo/compare/v12.3.1...v12.4.0) (2026-10-10)


### Features

* **purchase:** 采购订单新增强制结单, 剩余未入库件数作废 ([fd2d4ab](https://github.com/PolarisTime/Leo/commit/fd2d4ab8b48c490da300dfe823d0a0f3ee4f4fbd))

## [12.3.1](https://github.com/PolarisTime/Leo/compare/v12.3.0...v12.3.1) (2026-10-09)


### Bug Fixes

* **purchase:** 实际货值按行取整到分, 消除暂定金额的 ±0.01 伪差额 ([d1202bc](https://github.com/PolarisTime/Leo/commit/d1202bc2a3f02f18658624f632b870707ee7c2c7))

# [12.3.0](https://github.com/PolarisTime/Leo/compare/v12.2.0...v12.3.0) (2026-10-09)


### Bug Fixes

* **market:** 修复补数按列表页窗口取数导致历史日期全部失败，并区分休市无行情 ([38c9f8b](https://github.com/PolarisTime/Leo/commit/38c9f8b0613b5dfcccf803126c67d9d954ef3a4b))
* **system:** 取价地区改由 common 端口下发, 解除 market→purchase→system→market 模块环 ([a6fab42](https://github.com/PolarisTime/Leo/commit/a6fab42d4f17b22c4242147e884f07fbe9d6138b))


### Features

* **market:** 西本取价地区扩展到 69 个城市站 ([78c245f](https://github.com/PolarisTime/Leo/commit/78c245fa1b620957f60f7de7684b46141f7d0120))
* **ops:** 新增生产健康守卫并留存存储耗尽事故报告 ([03fbc5f](https://github.com/PolarisTime/Leo/commit/03fbc5f82b7cf417e0ce483d0b76e0ab20e5fc57))
* **purchase:** 采购订单响应新增未入库件数聚合 ([f126834](https://github.com/PolarisTime/Leo/commit/f1268342329a7904a29859f1b4557b1843831f89))
* **purchase:** 采购订单返回实际货值与差额 ([f980818](https://github.com/PolarisTime/Leo/commit/f98081804aa1277d0f3f0aabbe188b557b9c9a94))
* **purchase:** 采购订单返回已入库件数 ([a397451](https://github.com/PolarisTime/Leo/commit/a3974518ddc749f2409e51f40a1edcad670e616f))
* **runtime-config:** 运行时配置下发西本取价地区 ([f0040a9](https://github.com/PolarisTime/Leo/commit/f0040a956d49c14d60aa4363b8463e2a24ab22f6))

# [12.2.0](https://github.com/PolarisTime/Leo/compare/v12.1.1...v12.2.0) (2026-10-03)


### Bug Fixes

* **api:** 429 补上承诺过的 Retry-After 响应头 ([5a88640](https://github.com/PolarisTime/Leo/commit/5a88640776cb7f0708991da771e6e40018a7e929))
* **api:** 数据库连接获取失败由 500 改为 503 + Retry-After ([e8e9cae](https://github.com/PolarisTime/Leo/commit/e8e9cae44aa16ef48cba9fd9b523de9ff33634ec))
* **api:** 补 RateLimitFilter 的 @Component 注册，否则应用启动失败 ([c1b9d55](https://github.com/PolarisTime/Leo/commit/c1b9d55ec3455c87ebd73e9be151a54af406e5d2))
* **perf:** Redis 降级验证改为双实例对照，排除 token 过期造成的误判 ([37ace50](https://github.com/PolarisTime/Leo/commit/37ace50c67b9a5c65f1f04ee46498ec815f3a328))
* **perf:** trend 对计数器改用区间增量而非累计绝对值 ([eb9b3e6](https://github.com/PolarisTime/Leo/commit/eb9b3e629fc20a8f0d90905fb9a18f0b4a3abe53))
* **perf:** 修复 run.sh 中 resolve_shared_token 未定义导致的整体不可用 ([cff1207](https://github.com/PolarisTime/Leo/commit/cff1207c9fdb80322429361d168a542a8fdd7705))
* **perf:** 修复 soak 分段运行两个静默缺陷 ([7509963](https://github.com/PolarisTime/Leo/commit/7509963f7a9592c4c2b430a088ddf59e8fc05432))
* **perf:** 修复套件自身三类假数据源并补齐五项压测缺口结论 ([9f58159](https://github.com/PolarisTime/Leo/commit/9f581596fb8ef87ec30301f1736092a64458a6db))
* **perf:** 修复长时压测因 token 有效期假设而失效并改为分段运行 ([c6e564d](https://github.com/PolarisTime/Leo/commit/c6e564d07be8c9e9633e73892ec6e1def45b6312))
* **perf:** 冒烟脚本漏替换 {companyId} 致财务读接口必然 400 ([b93b494](https://github.com/PolarisTime/Leo/commit/b93b494b1e743b1edd0b308cbc2f21e6cfbc292e))
* **perf:** 泄漏趋势分析增加最小观测窗口保护 ([7a1357e](https://github.com/PolarisTime/Leo/commit/7a1357e5e404dd7d1b12dba29b71b5f65aa7fc55))


### Features

* **api:** 读路径双维度限流背压，默认关闭，超限 429 ([7baa485](https://github.com/PolarisTime/Leo/commit/7baa4852891ffd580728ec1429737e375e8e4bc5))
* **auth:** 消除登录乐观锁冲突，Redis 故障降级为 503，会话上限可配置 ([5966cc6](https://github.com/PolarisTime/Leo/commit/5966cc6fad4d5b8d5358f80475a44996e09b6b59))
* **market:** Mysteel 与西本取数增加有界退避重试 ([7988cde](https://github.com/PolarisTime/Leo/commit/7988cde6c5ba168eee19590e7a0af170e3b2be65))
* **sales:** 同一单据并发写增加服务端有界乐观锁重试 ([a1d252f](https://github.com/PolarisTime/Leo/commit/a1d252f2acacf2562c12ee65e61ba42c2db5f28d))


### Performance Improvements

* **auth:** 登录行锁窗口收尾执行并删除潜伏整行写入口 ([a83f1a4](https://github.com/PolarisTime/Leo/commit/a83f1a4bab39c889b4420f3b5a5d3690328782dc))
* **cache:** 权限缓存改为两级纪元按范围失效并引入单飞回源 ([22d493c](https://github.com/PolarisTime/Leo/commit/22d493c51c4ef7aa234d9d0db7edf5481941e7cd))
* **cleanup:** 清理脚本支持并发专项角色并清空压测残留 ([1f25211](https://github.com/PolarisTime/Leo/commit/1f2521193f627c52677e32a0586c308776278306))
* **export:** 导出接入并发闸门并缓存模板字节与布局元数据 ([fbab1f0](https://github.com/PolarisTime/Leo/commit/fbab1f02d18285d04c13ac4d89ea9d3ba628ba2f))
* **finance:** 资金台账分页由 3 条 SQL 合并为单条窗口查询 ([5df9e69](https://github.com/PolarisTime/Leo/commit/5df9e6917eb1f311542850cdc2b5293df729566f))
* **race:** 并发专项核对脚本接入 run_race，四场景 SQL 自动核对 ([50c2a6e](https://github.com/PolarisTime/Leo/commit/50c2a6e208905e050de20afca46202e21f28f673))
* **rbac:** 角色权限改增量替换，并发冲突 74.9% → 0%；幂等冲突改 409 ([dd82202](https://github.com/PolarisTime/Leo/commit/dd82202c4d52a107654bc27ab7942cd9c4ccc492))
* **sales:** 乐观锁重试退避默认改为 100ms（实测冲突率 74.6% → 53.1%） ([dce6214](https://github.com/PolarisTime/Leo/commit/dce6214d51919e6e22aa44359eb1dca7090e42de))

## [12.1.1](https://github.com/PolarisTime/Leo/compare/v12.1.0...v12.1.1) (2026-09-29)


### Performance Improvements

* **cache:** 权限集合与物料字典接入 Redis 缓存并修复项目缓存误清 ([9a29dc9](https://github.com/PolarisTime/Leo/commit/9a29dc94bb5bb4b586ce5a82c0589cd628ff3221))
* **finance:** 财务概览单次查询同时取回分页与汇总 ([ec347cf](https://github.com/PolarisTime/Leo/commit/ec347cf8686af9cca4a5077d1eb557936b2d75ae))

# [12.1.0](https://github.com/PolarisTime/Leo/compare/v12.0.0...v12.1.0) (2026-09-29)


### Features

* **inventory:** 出库可用量不足即拒绝并收敛守恒校验口径 ([51daaa5](https://github.com/PolarisTime/Leo/commit/51daaa5431878a011cd5e5be09295b41223bd15e))


### Reverts

* **pricelist:** 回退供应商价格表改造, 恢复手填比价 ([b80df5c](https://github.com/PolarisTime/Leo/commit/b80df5c13191fb3af2f06ea7a4da017edc9ce7e5))

# [12.0.0](https://github.com/PolarisTime/Leo/compare/v11.19.1...v12.0.0) (2026-09-28)


* feat(pricelist)!: 取消价格表版本语义并删除手填覆盖, 规格键字典改用商品信息∪比价单行键 ([02c6fd3](https://github.com/PolarisTime/Leo/commit/02c6fd3d50c94a4d81b5d42c4bc39d26ec0fd68b))


### Features

* **pricelist:** 价格表新增业务报价日期 quotedOn ([1c31661](https://github.com/PolarisTime/Leo/commit/1c31661e1e39be2783db9fec57ec63a3ca1fdd00))
* **pricelist:** 价格表缺定尺时按项目定尺加价推算现货价 ([faf5779](https://github.com/PolarisTime/Leo/commit/faf5779dfe20f619f6163b72e335808bd1badca0))
* **pricelist:** 新增值映射/别名表, 类别/材质/定尺/品牌四维度归一改可维护数据 ([6d42d36](https://github.com/PolarisTime/Leo/commit/6d42d36a87fb8e7ad5da90d3373d311cec165ede))


### BREAKING CHANGES

* 供应商价格表取消版本语义(一个供应商+品牌只有一张表, 同键重复创建 409);
比价单现货价只由当前价格表推导, mk_quote_item_price 不再被读/写;
PUT/DELETE /quote-sheets/{sheetId}/items/{itemId}/price-overrides/{brandName} 与
POST /quote-sheets/{sheetId}/price-pulls 已删除(旧前端调用返回 404);
GET /supplier-price-lists 去掉 status/releasedFrom/releasedTo 筛选, 排序白名单去掉
releasedAt/effectiveFrom/effectiveTo/status(传旧字段按契约 422), 默认 updatedAt DESC。

迁移 V170: 先按 updated_at(回退 created_at)归并历史多版本(保留最新, 其余置 deleted_flag=true),
再以 uk_supplier_price_list_supplier_brand(supplier_id, brand_name WHERE deleted_flag=false)
替换 uk_supplier_price_list_active; effective_from/effective_to 放宽为可空, released_at 保留
NOT NULL 并补 DEFAULT CURRENT_TIMESTAMP; 不删列、不改 V168/V169, COMMENT 全部标注"已取消版本语义"。

服务层: 删除自动归档旧版、同刻 409、ARCHIVED 不可改、QuoteAsOf 按报价时刻取版与价格固化;
POST 建表同键 409(唯一索引兜底)、PUT 全量替换条目幂等、列表默认按 updated_at 排序;
比价读路径只取当前价格表价, spotReason 仅 NO_LIST/NO_ITEM/NO_PRICE, priceListReleasedAt 兼容填
updated_at; 已落库手填值不再参与读, 也不再有落库入口(单据保存的 prices[] 一律忽略并保留既有 422 校验)。
历史价格快照能力随之移除: 若日后需要按单据冻结历史价, 需重新引入快照写入点(代码注释已标注)。

规格键字典: 来源改为 商品信息 md_material(deleted_flag=false)去品牌去重 ∪ 比价单 mk_quote_item
实际行键(仅未软删单据), 每次查询实时投影(商品信息新增物料后字典立即可见, 无需迁移或手工同步);
归一化三件套只在一处实现(类别 CategoryNormalizer: 直条≡螺纹钢; 规格取数字: Φ12→12;
定尺: -/空/NULL→空串, 9m/9M/9 米→9米, 再按 varchar(16) 截断), 字典 / 写库 / 比价行键匹配共用;
排序固定 类别→材质→规格→定尺(数值优先, 非数值末尾); 保存校验以字典为界(字典外 422),
读取不校验(字典外的历史条目仍可从 GET /{id}/items 读出, 不新增接口)。

测试: 真库守卫(新唯一索引、V170 无重复未删除行、同键 409、PUT 幂等、字典键集合与
「商品信息去品牌 ∪ 比价单行键」完全一致、不同品牌同键只一行、同事务新增物料即时可见、
字典外历史条目仍可读、定尺 9m 入库归一为 9米), 排序白名单与旧字段 422,
别名写库与 spec-catalog 取值一致, 定尺写法归一后仍能命中价格表条目,
现货价三种 NONE 原因、改价即时跟随、落库手填值不影响读结果、被删端点 404;
删除全部版本语义与手填覆盖相关用例。

## [11.19.1](https://github.com/PolarisTime/Leo/compare/v11.19.0...v11.19.1) (2026-09-28)


### Bug Fixes

* **deploy:** 进程脚本等业务与管理端口都释放, 并回填真实 java PID ([509e1a1](https://github.com/PolarisTime/Leo/commit/509e1a14bf074876178adce57f9da7990003469d))

# [11.19.0](https://github.com/PolarisTime/Leo/compare/v11.18.0...v11.19.0) (2026-09-28)


### Bug Fixes

* **pricelist:** 修复现货价未按品牌输出价格格与类别别名不匹配 ([a98e232](https://github.com/PolarisTime/Leo/commit/a98e232d280597dfa93198eb8cb108b7a513851f))
* **pricelist:** 修复规格全集无筛选查询的真库 500 ([edcdeae](https://github.com/PolarisTime/Leo/commit/edcdeae0cb8cc40e28440342f18edccde8ba46a5))
* **pricelist:** 批量保存推断自动带出的价格来源避免冻结为手填覆盖 ([d1a66a2](https://github.com/PolarisTime/Leo/commit/d1a66a22af96e3ad9e2260202b17af05f4416968))


### Features

* **pricelist:** 新增供应商价格表与比价现货价读时推导 ([77de39c](https://github.com/PolarisTime/Leo/commit/77de39c15cece14c1d42c06a89ddfbac94ccba0e))

# [11.18.0](https://github.com/PolarisTime/Leo/compare/v11.17.0...v11.18.0) (2026-09-28)


### Features

* **api:** 新增 module-exports 资源端点, 按记录 id 集合导出 xlsx ([3d73c4e](https://github.com/PolarisTime/Leo/commit/3d73c4ea6ec8846d76b95eff8df9d1c8503864a4))
* **quote-sheets:** 采购订单吨位响应补 brand 品牌字段 ([ca779bf](https://github.com/PolarisTime/Leo/commit/ca779bf2efe7560c97261a667e51d5f505ee2a28))

# [11.17.0](https://github.com/PolarisTime/Leo/compare/v11.16.0...v11.17.0) (2026-09-27)


### Features

* **quote-sheets:** 新增商品行顺序子资源, 支持拖动换行后持久化 ([0d9534d](https://github.com/PolarisTime/Leo/commit/0d9534dfaf3a409342b7607a77e403886806a09c))

# [11.16.0](https://github.com/PolarisTime/Leo/compare/v11.15.0...v11.16.0) (2026-09-27)


### Bug Fixes

* **api:** 修正行锁定语义注释并清理采购订单吨位死代码 ([29e8948](https://github.com/PolarisTime/Leo/commit/29e8948678b441524d31829dd9ae2c55f4dc4900))
* **attachment:** S3 预签名 Content-Disposition 改用 Spring 安全构造 ([243bf25](https://github.com/PolarisTime/Leo/commit/243bf25a4bcf1af8f2c24ec89e53c5f563fc2892))
* **attachment:** 本地存储加密开关误用 S3 配置, 并集中加密常量 ([6df38ea](https://github.com/PolarisTime/Leo/commit/6df38eaf7b886e20962aa9d10ec2fbabf6b040dd))
* **build:** 移除 PrintScriptService 未使用 import, 修复 checkstyle 阻塞 ([c6fe0c1](https://github.com/PolarisTime/Leo/commit/c6fe0c1e36eb11e835051f1f09aa09ac1af57247))
* **deps:** 回退 javers 至 7.9.0, 修复依赖升级导致的后端无法启动 ([83f4a0a](https://github.com/PolarisTime/Leo/commit/83f4a0a97ed24084a0454dadb80bbfd190835409))
* **migration:** 还原 V165 已执行内容, 修复 Flyway checksum 不匹配 ([d4223a1](https://github.com/PolarisTime/Leo/commit/d4223a12b21286aae6771c896d4870c3669eb205))
* **observability:** 完善后端日志(堆栈/MDC/路径/access log/动态级别) ([b92ba01](https://github.com/PolarisTime/Leo/commit/b92ba013312b9ffb685e09758de6f6dd9adf5ca1))
* **print-template:** 底版资源路径校验补充反斜杠穿越防护 ([f368175](https://github.com/PolarisTime/Leo/commit/f3681756732bb109a561b4c4f4be01de90d974c5))
* **security:** 状态变更受控动作权限门禁, 修复审核权限可被 update 绕过 ([606686c](https://github.com/PolarisTime/Leo/commit/606686c97cc81d1483f99a58e1a5db6b7e8d9224))


### Features

* **api:** 报价明细行级锁定作为采购订单关联门禁 ([914a29b](https://github.com/PolarisTime/Leo/commit/914a29b65c5fed6061092cba742299b44b303116))
* **print:** 项目级记忆上次打印所选模板 ([84a3004](https://github.com/PolarisTime/Leo/commit/84a3004b63fec2442f6de14c28e5ffee6814b300))
* **quotation:** 报单比价吨位扣减下沉到采购订单明细行, 支持按规格核对 ([ee44f6f](https://github.com/PolarisTime/Leo/commit/ee44f6f55d4002aac68dc870562ef3172540f793))

# [11.15.0](https://github.com/PolarisTime/Leo/compare/v11.14.0...v11.15.0) (2026-09-24)


### Bug Fixes

* **quotation:** 已采购改由采购订单关联推导, 修复反标记刷新后复现 ([660e0d0](https://github.com/PolarisTime/Leo/commit/660e0d02f680daf39224e3327f615f8f9e8834fc))


### Features

* **quotation:** 报单比价吨位支持关联采购订单并扣减已开吨位 ([64f4206](https://github.com/PolarisTime/Leo/commit/64f42063c11a4591635ba7223f10b0decf23d8ea))


### Performance Improvements

* **quotation:** 采购订单关联改批量解析, 清理死代码 ([74d1b0b](https://github.com/PolarisTime/Leo/commit/74d1b0bb9e134d4e02beff2b93f3ad34a50a859e))

# [11.14.0](https://github.com/PolarisTime/Leo/compare/v11.13.0...v11.14.0) (2026-09-22)


### Features

* **market:** 行情同步支持切换 Mysteel/西本数据源 ([9e5db98](https://github.com/PolarisTime/Leo/commit/9e5db98c6e4bba846a2fca7efd7d30c8d12213a6))

# [11.13.0](https://github.com/PolarisTime/Leo/compare/v11.12.0...v11.13.0) (2026-09-22)


### Features

* **quotation:** 报单比价支持西本按规格取价(无品牌) ([5dcdf8c](https://github.com/PolarisTime/Leo/commit/5dcdf8cedbe943d43e9226fa0a268f1a1bba437a))

# [11.12.0](https://github.com/PolarisTime/Leo/compare/v11.11.0...v11.12.0) (2026-09-22)


### Features

* **market:** 新增西本新干线作为第二行情数据源 ([9b1b6fa](https://github.com/PolarisTime/Leo/commit/9b1b6fa93243570167141bcd4e1ef4e9b99423ee))

# [11.11.0](https://github.com/PolarisTime/Leo/compare/v11.10.0...v11.11.0) (2026-09-22)


### Features

* **master:** 项目支持多条价格规定并交付核定选用 ([e00d1c4](https://github.com/PolarisTime/Leo/commit/e00d1c482346c2756de01369cd4606c2c820a550))

# [11.10.0](https://github.com/PolarisTime/Leo/compare/v11.9.0...v11.10.0) (2026-09-22)


### Features

* **master:** 项目资料支持网价浮动约定 ([bc45780](https://github.com/PolarisTime/Leo/commit/bc45780133139afb9e6cedbdc7507d9bfe58031b))

# [11.9.0](https://github.com/PolarisTime/Leo/compare/v11.8.1...v11.9.0) (2026-09-22)


### Features

* **quotation:** 报单比价行支持已采购标记 ([43505a5](https://github.com/PolarisTime/Leo/commit/43505a5c6582476ffa909e5663a5e2c685a85a66))

## [11.8.1](https://github.com/PolarisTime/Leo/compare/v11.8.0...v11.8.1) (2026-09-22)


### Bug Fixes

* **logistics:** 物流行级占用改以明细为唯一数量真源 ([087d260](https://github.com/PolarisTime/Leo/commit/087d260f921071cae225a762d8b0a498786ce1cf))

# [11.8.0](https://github.com/PolarisTime/Leo/compare/v11.7.2...v11.8.0) (2026-09-21)


### Features

* **logistics:** 物流单支持行级拆分与部分导入 ([571a276](https://github.com/PolarisTime/Leo/commit/571a276ea1e9758ab03955edeb5536d86c4b4b41))
* **purchase:** 采购入库支持行级拆分与多订单合并 ([d495a31](https://github.com/PolarisTime/Leo/commit/d495a31a97351f286fce307d5848857e5b39eef1))
* **sales:** 部分入库后按行放行销售并调整预付款抵扣 ([8dd39fe](https://github.com/PolarisTime/Leo/commit/8dd39fe5724b6a518332337049f21a30cc4ed403))


### Performance Improvements

* **logistics:** 物流单详情抓取图移除行级占用集合 ([bb26845](https://github.com/PolarisTime/Leo/commit/bb26845c11d511386b13bbc0114f9755cefe987d))

## [11.7.2](https://github.com/PolarisTime/Leo/compare/v11.7.1...v11.7.2) (2026-09-21)


### Bug Fixes

* **purchase:** 修复采购入库反审核锁序反转风险 ([1dc847b](https://github.com/PolarisTime/Leo/commit/1dc847bb2bafbbf1df6717e8422b80ddb51e6c83))


### Performance Improvements

* **trade:** 商品目录按请求解析一次避免逐行全量加载 ([5553894](https://github.com/PolarisTime/Leo/commit/555389427afad66e9cb6e51a7d5499fdefaf8775))

## [11.7.1](https://github.com/PolarisTime/Leo/compare/v11.7.0...v11.7.1) (2026-09-21)


### Bug Fixes

* **logistics:** 物流来源加锁前改用标量投影避免旧快照 ([2662830](https://github.com/PolarisTime/Leo/commit/26628304caa2d506c109c4b33ce3f466d2d4ad4b))
* **purchase:** 采购入库候选数量改用 long 累加防溢出 ([dd18c78](https://github.com/PolarisTime/Leo/commit/dd18c78e748875f7ba675e493dd043ba8da2be65))

# [11.7.0](https://github.com/PolarisTime/Leo/compare/v11.6.0...v11.7.0) (2026-09-21)


### Features

* **quotation:** 报价单商品行支持行级备注 ([7b26168](https://github.com/PolarisTime/Leo/commit/7b2616854be28f427531a04d5ffb6ccb72693617))

# [11.6.0](https://github.com/PolarisTime/Leo/compare/v11.5.1...v11.6.0) (2026-09-20)


### Features

* **quotation:** 报价单明细支持隔断行 ([4d8e973](https://github.com/PolarisTime/Leo/commit/4d8e9735007fd23e163debe569cda1a5d8ee4d3b))

## [11.5.1](https://github.com/PolarisTime/Leo/compare/v11.5.0...v11.5.1) (2026-09-17)


### Bug Fixes

* **rbac:** 禁止禁用内置角色, 避免管理员失去全部权限 ([304ed36](https://github.com/PolarisTime/Leo/commit/304ed36f089d7fe4f77032b7026b72d5c5c6cd5a))

# [11.5.0](https://github.com/PolarisTime/Leo/compare/v11.4.0...v11.5.0) (2026-09-17)


### Features

* **rbac:** 字段级权限落地(金额/成本读脱敏与单价写校验) ([98ab14b](https://github.com/PolarisTime/Leo/commit/98ab14b87e0d4310230f7088e4bd62a1e72499dd))

# [11.4.0](https://github.com/PolarisTime/Leo/compare/v11.3.0...v11.4.0) (2026-09-17)


### Bug Fixes

* **auth:** 个人账号自助接口改为仅需登录态 ([60b239a](https://github.com/PolarisTime/Leo/commit/60b239ab8dbc4fb2ff6c5ed1d4c1aff8f216f7b5))
* **rbac:** 禁止用户修改自己的角色 ([7351fb8](https://github.com/PolarisTime/Leo/commit/7351fb8e65711e890f13b59057bbafd82abf9aa1))


### Features

* **auth:** 登录响应返回当前用户权限集合 ([c386c99](https://github.com/PolarisTime/Leo/commit/c386c99a3c0329fb7f7046bb6da0ee2503b23d56))

# [11.3.0](https://github.com/PolarisTime/Leo/compare/v11.2.0...v11.3.0) (2026-09-17)


### Bug Fixes

* **config:** 时区配置非法时抛出可读错误 ([8d5246a](https://github.com/PolarisTime/Leo/commit/8d5246aabd9d7ffb465e4c905b4f7c7d4a87089d))
* **purchase:** 释放已删除采购入库单对采购订单明细的引用 ([954b0e2](https://github.com/PolarisTime/Leo/commit/954b0e22c924bb4215e1ad5850e2a17f07703b6a))
* **quotation:** 项目配置存在时不再按请求品牌重建快照 ([528172f](https://github.com/PolarisTime/Leo/commit/528172fca4d8cfbd075c0b88898e2d9c32826c2d))
* **search:** 单据流查询限制规模并统一软删与多值引用口径 ([04ce465](https://github.com/PolarisTime/Leo/commit/04ce465333817ee3630a47f61bb9e12b803110bc))
* **supplier:** 补齐经营品牌请求校验 ([c6a85c9](https://github.com/PolarisTime/Leo/commit/c6a85c91af9efa98d46d6d29ec8ebfe1569764fa))


### Features

* **print:** 拆分打印支持按勾选明细行拆分 ([2859cef](https://github.com/PolarisTime/Leo/commit/2859cef7c80fd2c836d7ae3db15f8d138788d81c))
* **supplier:** 经营品牌改为软删除并支持同名重新绑定 ([baa9f26](https://github.com/PolarisTime/Leo/commit/baa9f26afbfd88b1c54e02af060f8153b43493de))


### Performance Improvements

* **search:** 单据流补 trigram 索引并改分层批量查询 ([24344e3](https://github.com/PolarisTime/Leo/commit/24344e3088d039347bfffbea6b0cfe8957ec676c))

# [11.2.0](https://github.com/PolarisTime/Leo/compare/v11.1.4...v11.2.0) (2026-09-17)


### Bug Fixes

* **sales-contract:** 合同名称改为可空并补齐接口契约测试 ([91b5e78](https://github.com/PolarisTime/Leo/commit/91b5e78ce34cb6001569a24949e7728f07b13e49))
* **sales-contract:** 恢复销售合同入口授权并修正状态注释 ([7980434](https://github.com/PolarisTime/Leo/commit/7980434e35b9c3b4b7fa83cb0f1a037ea012a0ba))


### Features

* **sales-contract:** 新增销售合同模块 P1 后端 ([0d58e8c](https://github.com/PolarisTime/Leo/commit/0d58e8cc397e5ac5cc345085076ce7c1bbade587))
* **search:** 新增按单号查询采购销售物流单据流向 ([6b60814](https://github.com/PolarisTime/Leo/commit/6b6081465cafef4d9ac06be18f364aa7b30d563f))
* **supplier:** 新增供应商经营品牌绑定与选项品牌输出 ([4cb353a](https://github.com/PolarisTime/Leo/commit/4cb353af9e19ba18237287f60884dd5d83ea57fa))

## [11.1.4](https://github.com/PolarisTime/Leo/compare/v11.1.3...v11.1.4) (2026-09-17)


### Bug Fixes

* **quotation:** 现货价品牌以项目配置为唯一真源并全量协调快照 ([b7e7a28](https://github.com/PolarisTime/Leo/commit/b7e7a28a6ada1d4801701c521c7186f38e57b6fa))

## [11.1.2](https://github.com/PolarisTime/Leo/compare/v11.1.1...v11.1.2) (2026-09-17)


### Bug Fixes

* **quotation:** 拒绝报价子实体集合中的空元素避免 500 ([b90ab75](https://github.com/PolarisTime/Leo/commit/b90ab750409f0d562313127d205a1936e4a66480))

## [11.1.1](https://github.com/PolarisTime/Leo/compare/v11.1.0...v11.1.1) (2026-09-16)


### Bug Fixes

* **quotation:** 修复报价版本回读、版本恒加一与行号空洞误拒 ([0b41b73](https://github.com/PolarisTime/Leo/commit/0b41b7385bfc4541a15b071747823ecd40752d7b))
* **quotation:** 修复整体替换版本漏增、规格数量锁与锁冲突映射 ([7f44597](https://github.com/PolarisTime/Leo/commit/7f445974a06c46d154933f5ef88bafd69a605ed0))
* **quotation:** 消除报价单查询多 bag 抓取导致的生产 500 ([9fc4b42](https://github.com/PolarisTime/Leo/commit/9fc4b42c0576afd3019430bffde68ef153bac7cc))

# [11.1.0](https://github.com/PolarisTime/Leo/compare/v11.0.2...v11.1.0) (2026-09-16)


### Features

* **market:** 报价单支持锁定报单规格和数量 ([8055c86](https://github.com/PolarisTime/Leo/commit/8055c8630379bc758dcd10648e3d68d947fcf5a4))

## [11.0.1](https://github.com/PolarisTime/Leo/compare/v11.0.0...v11.0.1) (2026-09-16)


### Bug Fixes

* **market:** 报单比价改为按名称协调子实体避免唯一键 409 ([7d6ed7c](https://github.com/PolarisTime/Leo/commit/7d6ed7cbe71f0873dfe83669abca420ad43fb10c))

# [11.0.0](https://github.com/PolarisTime/Leo/compare/v10.13.0...v11.0.0) (2026-09-16)


* fix(market)!: 报单比价乐观并发对齐 HTTP 规范并支持签出锁强制接管 ([4b5ead3](https://github.com/PolarisTime/Leo/commit/4b5ead3028e5510160a98a8cac2bb3ee9bed737b))


### Features

* **market:** 报价单支持行级保存与编辑签出锁 ([3b05583](https://github.com/PolarisTime/Leo/commit/3b055831ea53d9e42add8fc92a47c3d3c136444e))


### BREAKING CHANGES

* 报价单与项目配置写接口的版本不匹配由 409 改为 412，缺少版本
前置条件默认返回 428；客户端必须改用 X-Resource-Version 携带版本（If-Match 仍兼容）。

# [10.13.0](https://github.com/PolarisTime/Leo/compare/v10.12.1...v10.13.0) (2026-09-16)


### Features

* **market:** 报价单与项目配置支持 If-Match 乐观并发 ([4ca9e99](https://github.com/PolarisTime/Leo/commit/4ca9e999ebcf556805e4d7f913991158a64bdd9e))

## [10.12.1](https://github.com/PolarisTime/Leo/compare/v10.12.0...v10.12.1) (2026-09-16)


### Bug Fixes

* **market:** 比价项目配置并发保存串行化并冲突重试，避免 409 ([8ced6e1](https://github.com/PolarisTime/Leo/commit/8ced6e11c988572d7e5c2e367d3d7aa5a03ac8d5))

# [10.12.0](https://github.com/PolarisTime/Leo/compare/v10.11.0...v10.12.0) (2026-09-16)


### Features

* **master:** 供应商资料新增简称，供受限场景展示 ([f85da79](https://github.com/PolarisTime/Leo/commit/f85da797395e559d28cc881bd8012615f75f33a0))

# [10.11.0](https://github.com/PolarisTime/Leo/compare/v10.10.0...v10.11.0) (2026-09-16)


### Bug Fixes

* **market:** 移除 QuoteSheetService 未使用的 Objects 导入以通过 checkstyle ([1e8b572](https://github.com/PolarisTime/Leo/commit/1e8b5726673ffeac1fb518b8176e3640efe00758))


### Features

* **market:** 比价单支持供应商标识、参照锁定与项目级配置持久化 ([c5dae99](https://github.com/PolarisTime/Leo/commit/c5dae99c822c0d888c8d85d23f1f3ffbe365dc2a))

# [10.10.0](https://github.com/PolarisTime/Leo/compare/v10.9.0...v10.10.0) (2026-09-16)


### Features

* **market:** 行情同步支持按时段(上午/中午/下午)选择性同步 ([301a170](https://github.com/PolarisTime/Leo/commit/301a1705601ac49797ddb845a5377aebfbd5bc50))

# [10.9.0](https://github.com/PolarisTime/Leo/compare/v10.8.0...v10.9.0) (2026-09-16)


### Bug Fixes

* **auth:** 修复账号删除会话吊销顺序并补齐撤销原因约束 ([553a7e7](https://github.com/PolarisTime/Leo/commit/553a7e711b8944d82b0df6d1b7869c442be5cda7))
* **erp:** 修复审计发现的正确性、并发、索引与性能问题 ([cb205f1](https://github.com/PolarisTime/Leo/commit/cb205f1a9dbcac6bec08111b8f30687fbf846192))
* **inventory:** 稳定来源占用加锁顺序并消除移动加权舍入残值 ([42a820e](https://github.com/PolarisTime/Leo/commit/42a820e4108733900b657a81bc75e623069c9d09))
* **sales-return:** 退货来源候选仅返回可退明细 ([33b803e](https://github.com/PolarisTime/Leo/commit/33b803e26ab46cb5058725178136263e00cc0292))
* **security:** 角色响应补充权限数与用户数 ([a43a0ea](https://github.com/PolarisTime/Leo/commit/a43a0ea0415a47554f39a6e1522d34915f98d240))
* **statement:** 客户对账汇总支持方向筛选并补充查询层测试 ([94be9b2](https://github.com/PolarisTime/Leo/commit/94be9b2def0e29028fb3b824afd9e58b3def1cca))


### Features

* **auth:** 新增多用户账号管理 API 并放开单账号约束 ([d1acc34](https://github.com/PolarisTime/Leo/commit/d1acc34fe76a3f93aafcf25f13d6dc13a0236aa9))
* **inventory:** 库存响应富化物料信息并支持期初回填 ([92f2438](https://github.com/PolarisTime/Leo/commit/92f243864c8ae3e466a61501a47c460415618037))
* **inventory:** 新增库存台账与移动加权成本 ([01aec99](https://github.com/PolarisTime/Leo/commit/01aec994aa917e56aaa8bfac11bb568030481a52))
* **master-data:** 新增商品主数据版本历史、导入预览与批次回滚 ([635db8d](https://github.com/PolarisTime/Leo/commit/635db8d168a783c9b6beaacb13ed8f7ee7533acc))
* **print:** 支持按每份件数拆分打印 ([cbaa4fa](https://github.com/PolarisTime/Leo/commit/cbaa4fa6bfec159b9aa21e84ffe911535ac55108))
* **print:** 支持销售退货单打印数据来源 ([6e9d097](https://github.com/PolarisTime/Leo/commit/6e9d09776a1440f0fc7cb56c003ae12999d59805))
* **sales-outbound:** 支持部分出库（累计覆盖） ([1c1412a](https://github.com/PolarisTime/Leo/commit/1c1412a7202a70e1c418a3374dddc33c3f224b66))
* **sales-return:** 新增销售退货单与订单派生数量、单据流 ([9c2f368](https://github.com/PolarisTime/Leo/commit/9c2f3681eb5dd3547e4d73944cb0a7c9f51810ef))
* **security:** 可扩展端点权限模型（资源:动作细化） ([deb0335](https://github.com/PolarisTime/Leo/commit/deb03350543ce4abc35248988c50abc13fcb7164))
* **security:** 权限全量铺开并支持 resource:* 通配 ([9b9e868](https://github.com/PolarisTime/Leo/commit/9b9e868269a122688fa814ab171e8355091bc146))
* **security:** 落地 RBAC0 用户-角色-权限落库 ([7336933](https://github.com/PolarisTime/Leo/commit/733693342a697b5e2e73b44789a2fe8778588c4f))
* **statement:** 新增红字对账单与退货净额冲销 ([00c7fc7](https://github.com/PolarisTime/Leo/commit/00c7fc70c083c4ae20f98b45aa18029393d60db5))


### Performance Improvements

* **inventory:** 库存余额改为增量快照表 ([b0886b6](https://github.com/PolarisTime/Leo/commit/b0886b66ccc727c89d9eb77fa869379d90530dc0))

# [10.8.0](https://github.com/PolarisTime/Leo/compare/v10.7.0...v10.8.0) (2026-09-12)


### Bug Fixes

* **print:** 修正物流对账模板校验值口径并收敛 seed 状态 ([00b15b5](https://github.com/PolarisTime/Leo/commit/00b15b573a73959e861935449df42517cda9542e))
* **print:** 加固打印模板上传与唯一性契约 ([70da2a5](https://github.com/PolarisTime/Leo/commit/70da2a534e4b1b43fa758be0a24cd73057f9f098))
* **print:** 无附加费用时隐藏费用段并将汇总行居中 ([1e49ecb](https://github.com/PolarisTime/Leo/commit/1e49ecb694065f91ba8ffe4d3752689959a4e0a7))
* **print:** 销售订单A4汇总区改两行并对齐熠祺版式 ([78c5193](https://github.com/PolarisTime/Leo/commit/78c519341a8a28241b9f656bac69acd1c808a934))


### Features

* **print:** 文件托管模板支持默认标记 ([b29e3ca](https://github.com/PolarisTime/Leo/commit/b29e3ca6c75793e984f5bd0b87b5d68873f2b1a8))
* **print:** 销售订单 A4 模板打印附加费用 ([c7535aa](https://github.com/PolarisTime/Leo/commit/c7535aa1b4fe09c5ce939cae2327079563a87b71))
* **print:** 销售订单A4附加费用展示明细与中文大写金额 ([a127a64](https://github.com/PolarisTime/Leo/commit/a127a64eecadce2d07e222d5a723982775ca9d6d))


### Reverts

* **print:** 回退销售订单模板附加费用打印 ([c713f7b](https://github.com/PolarisTime/Leo/commit/c713f7b1e432ea092a945e1ac0a7d4a29e7559c6))

# [10.7.0](https://github.com/PolarisTime/Leo/compare/v10.6.2...v10.7.0) (2026-09-12)


### Bug Fixes

* **api:** 分页参数、日期区间与数据库约束异常统一为 4xx ([639d312](https://github.com/PolarisTime/Leo/commit/639d312af22674b85525f0e80cbfc4dc7c9c1ef8))
* **api:** 分页排序加唯一兜底并将语义校验统一为 422 ([46f4b11](https://github.com/PolarisTime/Leo/commit/46f4b1166165875f2f508263a07549b1bdbbe9c4))
* **api:** 编码签发 Location 提供可回读 GET 资源 ([3bfaec3](https://github.com/PolarisTime/Leo/commit/3bfaec34a447ad8fa8f623b5c669b2141b4b5ace))
* **auth:** 登录令牌过期时间以数值返回 ([b57991e](https://github.com/PolarisTime/Leo/commit/b57991eaa9d164b1835550810933f5105b94aa37))
* **ci:** 更新 ArchUnit 冻结基线以匹配服务拆分后的类 ([2526a2d](https://github.com/PolarisTime/Leo/commit/2526a2dc9bc294488365fbee037f3a1c79e5de53))
* **ci:** 清理未使用 import 并替换 Executors 工厂方法 ([0b6d577](https://github.com/PolarisTime/Leo/commit/0b6d5772adac63db0aeadbf88f8156a1510ef51e))
* **db:** 清洗结算主体名称并重跑名称快照同步 ([4cb5daa](https://github.com/PolarisTime/Leo/commit/4cb5daaf47fc7d873c189feea32d16036ad4da98))
* **market:** 修复中文键配置导致应用启动失败 ([fd99438](https://github.com/PolarisTime/Leo/commit/fd994385613d8dcd78def8c497b6c610dcf9a003))
* **market:** 行情标题时间解析兼容全角括号 ([8b2c1f0](https://github.com/PolarisTime/Leo/commit/8b2c1f0988c1a9220b73259bfb7bc2873d668e2a))
* **material:** 请求字段按列长度校验，超长返回 422 ([9d362de](https://github.com/PolarisTime/Leo/commit/9d362de360cbfe5b4596b85052dced672ed955b8))
* **purchase:** 修复采购订单可用量汇总空映射下的空指针并补充单测 ([b809013](https://github.com/PolarisTime/Leo/commit/b809013b3e4937df51395add837dc3b6c273974a))
* **validation:** 数值精度显式校验与主数据字符串归一化 ([79696b5](https://github.com/PolarisTime/Leo/commit/79696b559b6f47099934718edf844d093cd7acba))
* **validation:** 请求体字符串反序列化统一 trim 并清洗历史主数据 ([d626a2f](https://github.com/PolarisTime/Leo/commit/d626a2f4af34170ebe4407804171aa99aae74f93))


### Features

* **api:** 增加 ETag/条件请求与 multipart 幂等 ([048870c](https://github.com/PolarisTime/Leo/commit/048870c21fa31df2529b5ce6e48e17bc139ea021))
* **api:** 对高风险写接口强制幂等键 ([5ad166e](https://github.com/PolarisTime/Leo/commit/5ad166ed438afdc39d71b339ae9ecd351204d289))
* **api:** 幂等强制扩面到全部副作用写接口 ([e62448a](https://github.com/PolarisTime/Leo/commit/e62448a0b05a0f73a8cc72ac2038f4ef44ecd78c))
* **api:** 选项接口增加返回上界，避免无界列表 ([92f2a62](https://github.com/PolarisTime/Leo/commit/92f2a62706902f0aabb2d9bd60b4c80534a2a160))
* **api:** 雪花 ID 入参拒绝超出 JS 安全整数范围的数值 ([786e71f](https://github.com/PolarisTime/Leo/commit/786e71fa31e9d06ccc369231243712098153273c))
* **attachment:** 新增资源型附件内容端点 ([50746e2](https://github.com/PolarisTime/Leo/commit/50746e254e0fa22d3e06d7f149eab8a425b32043))
* **cache:** 缓存故障改为 fail-open 并记录日志 ([c4758fa](https://github.com/PolarisTime/Leo/commit/c4758fab945182cc756835059fa4bfcd9494ed9e))
* **cache:** 补齐项目/仓库/物料类别/结算主体选项缓存与失效 ([396c08d](https://github.com/PolarisTime/Leo/commit/396c08d78bf7f7bb10dae383e969dca9981c393c))
* **market:** 抓取支持经跳板机 SSH 远程取数 ([91aefdb](https://github.com/PolarisTime/Leo/commit/91aefdb4cfb8b40ef0ba019d2db81e05ae252b7d))
* **market:** 新增同步记录分页接口 ([7f3d864](https://github.com/PolarisTime/Leo/commit/7f3d8641fb44547adf85acbde0294a298308d824))
* **market:** 新增比价报价单落库与采购订单选项接口 ([b0ed01c](https://github.com/PolarisTime/Leo/commit/b0ed01c2a44c2805c249c3c2499f8d7c47a9f347))
* **market:** 新增行情日历接口给前端日历点位 ([561f2a5](https://github.com/PolarisTime/Leo/commit/561f2a5ce8778e441e35f1559440d9004d96d9fe))
* **market:** 新增行情补数(启动按配置同步最近N天) ([0cb0853](https://github.com/PolarisTime/Leo/commit/0cb0853197d8a49cd5f16d1e349631b082ba4d52))
* **market:** 新增钢材行情抓取、按时段入库与商品价格匹配模块 ([05ccc26](https://github.com/PolarisTime/Leo/commit/05ccc269e4e0d1870b61637bd1b975861f3fd251))
* **market:** 日历返回时段行数并新增区间补数接口 ([a33c34f](https://github.com/PolarisTime/Leo/commit/a33c34f0d5296dd2ce406300d7e0c88df6e9fc8d))
* **market:** 行情同步支持一天多时段并优化抓取 ([e4050f2](https://github.com/PolarisTime/Leo/commit/e4050f2a0703a695e342b713cde055ab20f72735))
* **market:** 补数失败明细与行情涨跌筛选 ([2f4ea75](https://github.com/PolarisTime/Leo/commit/2f4ea75ee0a9b6e509b707e88828afa7d0301a1c))
* **master:** 主数据聚合增加乐观锁版本并新增 Flyway 迁移 ([837302d](https://github.com/PolarisTime/Leo/commit/837302d46be2d7d9963860974a7d39433b37eed0))
* **master:** 新增商品品牌选项接口 GET /materials/brands ([4e05e7c](https://github.com/PolarisTime/Leo/commit/4e05e7c66ee3a84c5e50c87b3add92cec0869d1d))
* **material:** 新增商品导出与导入资源端点 ([f549441](https://github.com/PolarisTime/Leo/commit/f549441199174be9c6cf5cf289f4bd5d5b86be4c))
* **print:** 打印输出资源化为 print-exports / print-previews ([d6ebf78](https://github.com/PolarisTime/Leo/commit/d6ebf78798da316930ae5fdf97f2b960f05381ed))
* **sales,purchase:** 出库/入库审核资源化 ([c28077c](https://github.com/PolarisTime/Leo/commit/c28077cd98ba82a6ee5f99913e825bd102fc9af5))
* **sales:** 销售订单交付核定/完成资源化 ([f8511cf](https://github.com/PolarisTime/Leo/commit/f8511cf868048e744849f20ef83bbf85df1b6618))
* **statement,logistics:** 物流单/对账单审核确认资源化 ([36cecd9](https://github.com/PolarisTime/Leo/commit/36cecd98ed879f5298b3f748bfc811833cd65cca))
* **validation:** 查询与路径参数绑定统一 trim ([d3af2df](https://github.com/PolarisTime/Leo/commit/d3af2df7a37fdf9223263d68582a0b0d0cfe1b5f))

## [10.6.2](https://github.com/PolarisTime/Leo/compare/v10.6.1...v10.6.2) (2026-09-08)


### Bug Fixes

* **api:** 采购订单被销售订单关联纳入经采购入库的间接引用链路 ([9846575](https://github.com/PolarisTime/Leo/commit/9846575cf8c2dc2fcbddcf82e917debed3eb1bf5))

## [10.6.1](https://github.com/PolarisTime/Leo/compare/v10.6.0...v10.6.1) (2026-09-08)


### Bug Fixes

* **api:** 修复仅按下游模块关联筛选时订单列表为空的问题 ([9bd28b3](https://github.com/PolarisTime/Leo/commit/9bd28b3864f6c1545ea59b367f8fc77ea4a500f6))

# [10.6.0](https://github.com/PolarisTime/Leo/compare/v10.5.0...v10.6.0) (2026-09-07)


### Features

* **api:** 订单分页查询新增下游模块关联筛选参数 ([9a56e12](https://github.com/PolarisTime/Leo/commit/9a56e12d22a622220049d1e63249382839d1fba1))

# [10.5.0](https://github.com/PolarisTime/Leo/compare/v10.4.3...v10.5.0) (2026-09-02)


### Features

* **orders:** 增加订单关联状态筛选 ([0094122](https://github.com/PolarisTime/Leo/commit/0094122c7e7fde9ed12744b6e41f3a1e5ed22448))

## [10.4.3](https://github.com/PolarisTime/Leo/compare/v10.4.2...v10.4.3) (2026-09-01)


### Bug Fixes

* **orders:** 修复待处理查询日期参数类型 ([b20bc9e](https://github.com/PolarisTime/Leo/commit/b20bc9ed26403c72604bfc7b3b62aed216364c0d))

## [10.4.2](https://github.com/PolarisTime/Leo/compare/v10.4.1...v10.4.2) (2026-09-01)


### Bug Fixes

* **orders:** 处理空关键字查询参数 ([05987ed](https://github.com/PolarisTime/Leo/commit/05987ed183ec643b78b885e9ccffcdcd30cb08ce))

## [10.4.1](https://github.com/PolarisTime/Leo/compare/v10.4.0...v10.4.1) (2026-09-01)


### Bug Fixes

* **orders:** 修复待处理查询字符串匹配 ([093feec](https://github.com/PolarisTime/Leo/commit/093feec91e3cfa902556cc39392f93aeba68e797))

# [10.4.0](https://github.com/PolarisTime/Leo/compare/v10.3.2...v10.4.0) (2026-09-01)


### Bug Fixes

* **orders:** 修复待处理订单查询架构依赖 ([c33382d](https://github.com/PolarisTime/Leo/commit/c33382d6a48801dc98d7db85030f473b83445449))


### Features

* **orders:** 增加订单下游引用状态与待处理筛选 ([69c802d](https://github.com/PolarisTime/Leo/commit/69c802d39486c63ad940d93091e237bf077b95c4))

## [10.3.2](https://github.com/PolarisTime/Leo/compare/v10.3.1...v10.3.2) (2026-09-01)


### Bug Fixes

* **print:** 优化物流对账单默认PDF模板 ([8c00060](https://github.com/PolarisTime/Leo/commit/8c00060928f8c88d2a224115846c5c5253a23c32))

## [10.3.1](https://github.com/PolarisTime/Leo/compare/v10.3.0...v10.3.1) (2026-09-01)


### Bug Fixes

* **print:** 移除物流对账单组内小计 ([0075418](https://github.com/PolarisTime/Leo/commit/0075418b29fecbbeb90aac981cf32938d8aa78db))

# [10.3.0](https://github.com/PolarisTime/Leo/compare/v10.2.1...v10.3.0) (2026-08-29)


### Features

* **statement:** 支持物流对账单明细按单号或日期排序 ([ea3b581](https://github.com/PolarisTime/Leo/commit/ea3b581665918ea1abd00d89d249152f559c6967))

## [10.2.1](https://github.com/PolarisTime/Leo/compare/v10.2.0...v10.2.1) (2026-08-26)


### Bug Fixes

* **print:** 省略 PDF 输出未使用字段 ([50d46e0](https://github.com/PolarisTime/Leo/commit/50d46e04d5b6bb7dff65b643007a3658d3e2d799))

# [10.2.0](https://github.com/PolarisTime/Leo/compare/v10.1.0...v10.2.0) (2026-08-25)


### Bug Fixes

* **architecture:** 移除项目模块跨边界实体依赖 ([b46ed61](https://github.com/PolarisTime/Leo/commit/b46ed612bfa4d14d8fccc19f5344fb19e488b55a))
* **build:** 隔离 Maven 用户级启动配置 ([7fbf021](https://github.com/PolarisTime/Leo/commit/7fbf021723b2318f272e6b01cc572518373a802e))
* **database:** 恢复已执行的 V126 迁移脚本 ([5518760](https://github.com/PolarisTime/Leo/commit/55187608cb3ff3ebba603bd918975c4b6a6c743a))
* **finance:** 让收款和台账调整遵循项目结算主体 ([8d43ff5](https://github.com/PolarisTime/Leo/commit/8d43ff5cd0903c75dfddd4ab2bc93e2a85cd6cfc))
* **print:** 适配对账单打印作业明细 ([0f04815](https://github.com/PolarisTime/Leo/commit/0f0481519bc8698e20e09f8c2bf9be51bc238cb1))
* **statement:** 候选订单主体跟随项目配置 ([40062d3](https://github.com/PolarisTime/Leo/commit/40062d349e3760637dbc10effe2e9160fd88dbd3))
* **statement:** 按项目配置唯一结算主体生成客户对账单 ([e571f4c](https://github.com/PolarisTime/Leo/commit/e571f4c6fca8dbceb74ec119d7b64ba0b8ce6289))


### Features

* **finance:** 返回客户对账单交货日期 ([69e53a4](https://github.com/PolarisTime/Leo/commit/69e53a48f54f70e4a0d48d2692463f247cfeca7c))
* **master:** 为项目增加结算主体 ([6e4ffa2](https://github.com/PolarisTime/Leo/commit/6e4ffa2e048199c8728fbeae4889d9cef5fd85c3))
* **print:** 新增客户对账单 iText 分组模板 ([315365a](https://github.com/PolarisTime/Leo/commit/315365a842fb69c3f230c6707f53effa975ee1f3))

# [10.1.0](https://github.com/PolarisTime/Leo/compare/v10.0.1...v10.1.0) (2026-08-24)


### Bug Fixes

* **startup:** 修复交易物料支持组件启动失败 ([e144f33](https://github.com/PolarisTime/Leo/commit/e144f33dc5edb21d5f2d30a02de2ef98bc2ab518))


### Features

* **finance:** 支持收付款资金账户 ([2119b37](https://github.com/PolarisTime/Leo/commit/2119b37a2a43d275bb2254d1515bc59449c972d9))

## [10.0.1](https://github.com/PolarisTime/Leo/compare/v10.0.0...v10.0.1) (2026-08-24)


### Bug Fixes

* **auth:** 优化鉴权快照与缓存失效链路 ([f38f086](https://github.com/PolarisTime/Leo/commit/f38f086dd5fbd91cdd6cd6f21fe2ddbcb21e2e59))
* **finance:** 修复财务概览默认排序报错 ([90201cd](https://github.com/PolarisTime/Leo/commit/90201cd17ac86a6b15c4e2af98ceb5f9394a2645))

# [10.0.0](https://github.com/PolarisTime/Leo/compare/v9.12.0...v10.0.0) (2026-08-24)


* refactor(api)!: 收付款与对账单保存并审核资源化 ([81660e2](https://github.com/PolarisTime/Leo/commit/81660e22b1e0756f5500e4c9c0c7800133c40c85))
* refactor(api)!: 采购销售物流五单据保存并审核资源化 ([2d4ff0f](https://github.com/PolarisTime/Leo/commit/2d4ff0fada60b7b69407fdb725a6ce071929bcf1))


### Bug Fixes

* **ci:** 修复后端架构与发布门禁 ([3cb8e6f](https://github.com/PolarisTime/Leo/commit/3cb8e6f289e5920bf26e2835ccdee6eecdb667e8))
* **common:** 统一关键字搜索为转义忽略大小写语义 ([31d87ae](https://github.com/PolarisTime/Leo/commit/31d87ae974496daafbe87cf65fed122fba382c33))
* **material:** 商品类别分页接入排序白名单 ([0dfa85a](https://github.com/PolarisTime/Leo/commit/0dfa85a44a2a040a79c419c5d9e760efa556d396))
* **printtemplate:** 打印取数显式列化与渲染健壮性 ([142388b](https://github.com/PolarisTime/Leo/commit/142388b792af093b69ca79ddd1991adf935d2f2e))
* **print:** 销售订单 Excel 导出重量强制 3 位小数并拼接 12 米规格 ([be92c59](https://github.com/PolarisTime/Leo/commit/be92c599185480b62a642d2450e15a6085674558))


### Features

* **api:** 创建语义端点状态码修正与信任模型文档 ([5b0bcf8](https://github.com/PolarisTime/Leo/commit/5b0bcf83032c92338d9ff722e6a4447816161604))
* **charge:** 通用单据附加费用表与三模块接入 ([e44c0e4](https://github.com/PolarisTime/Leo/commit/e44c0e4dd144a296d8e044223227a4b89360fb34))
* **common:** 补齐 429 限流错误映射 ([cd47d20](https://github.com/PolarisTime/Leo/commit/cd47d2083ceadf95f8b5262ea50bf8b3a330c88b))
* **material:** CSV 导入响应补齐行级结果明细 ([bc6e8b6](https://github.com/PolarisTime/Leo/commit/bc6e8b645970de5f6e22abbbd8b95ce2e93b88f5))
* **material:** 商品资料增加商品类型支持附加费用 ([aa0dcc5](https://github.com/PolarisTime/Leo/commit/aa0dcc5fedc3537e52537df8bf433acd5dc00afa))
* **printtemplate:** COORD 模板保存侧增加 LODOP 指令白名单校验 ([73954ac](https://github.com/PolarisTime/Leo/commit/73954ace93f551ba1714bb6a0d65e96e56c37a28))
* **printtemplate:** 模板表唯一约束与乐观锁 ([3a02197](https://github.com/PolarisTime/Leo/commit/3a02197c88e8b23287d1092a1558b10a67cb36c7))


### BREAKING CHANGES

* 五个单据模块的 save-and-audit 端点移除，
前端已同批切换为 audit 请求标志位
* /receipts、/payments、/customer-statements、/freight-statements
的 save-and-audit 端点移除，前端已同批切换为 audit 请求标志位

# [9.12.0](https://github.com/PolarisTime/Leo/compare/v9.11.0...v9.12.0) (2026-08-21)


### Features

* **material:** 商品导入身份冲突改为更新已有商品并返回行级结果明细 ([232bb00](https://github.com/PolarisTime/Leo/commit/232bb00b8f2236ad7b4da88cf6b7eafaeb635f27))

# [9.11.0](https://github.com/PolarisTime/Leo/compare/v9.10.4...v9.11.0) (2026-08-10)


### Features

* **print:** 物流对账单模板无框化并新增分组小计行 ([c38e559](https://github.com/PolarisTime/Leo/commit/c38e559d65f709019476e96091928a88781c204d))

## [9.10.4](https://github.com/PolarisTime/Leo/compare/v9.10.3...v9.10.4) (2026-08-09)


### Bug Fixes

* **freight-statement:** 返回来源物流单运费信息 ([4ad2feb](https://github.com/PolarisTime/Leo/commit/4ad2feb1bf567f23e4dcf6060991c056f0a16bab))
* **print:** 优化物流对账单续页与表头宽度 ([094af45](https://github.com/PolarisTime/Leo/commit/094af457f7292f53cba282e40a59848fc1c71f7e))

## [9.10.3](https://github.com/PolarisTime/Leo/compare/v9.10.2...v9.10.3) (2026-08-08)


### Bug Fixes

* **print:** 优化物流对账单分组表头与黑白打印 ([cf6f98d](https://github.com/PolarisTime/Leo/commit/cf6f98d6af563d2d157933031d69140f7604bd68))

## [9.10.2](https://github.com/PolarisTime/Leo/compare/v9.10.1...v9.10.2) (2026-08-08)


### Bug Fixes

* **print:** 修复物流对账单分组分页与模板渲染 ([e22d88f](https://github.com/PolarisTime/Leo/commit/e22d88f269c6ee31edec909f708e2deb2ae1cd15))

## [9.10.1](https://github.com/PolarisTime/Leo/compare/v9.10.0...v9.10.1) (2026-08-08)


### Bug Fixes

* **print:** 物流对账单表头仅在首页显示 ([85d9849](https://github.com/PolarisTime/Leo/commit/85d9849cb0fb34099ec00a87b167d608eb25a8df))

# [9.10.0](https://github.com/PolarisTime/Leo/compare/v9.9.0...v9.10.0) (2026-08-06)


### Bug Fixes

* **sales-order:** 交付核定状态下保存误判为不能编辑 ([b9d3bd9](https://github.com/PolarisTime/Leo/commit/b9d3bd97158d63eb53909f8857a2ffb425edd129))


### Features

* **column-settings:** 列设置支持 columnSizes 远程同步 ([a56d7a0](https://github.com/PolarisTime/Leo/commit/a56d7a00cbb40f66313d40d75ba74078dd68f2f9))

# [9.9.0](https://github.com/PolarisTime/Leo/compare/v9.8.0...v9.9.0) (2026-08-05)


### Bug Fixes

* **print:** 打印模板文件同步的状态写入收敛到 ApplyService ([10e41f5](https://github.com/PolarisTime/Leo/commit/10e41f5a403a5e73a1b036779d245f9c88dbfae4))
* **sales-outbound:** 兼容精简保存 payload，材料类字段按来源明细重载 ([0f9d91c](https://github.com/PolarisTime/Leo/commit/0f9d91c2d3bab45ef61fed527226bd2afbd89b83))


### Features

* **print:** 打印模板文件跟随部署自动同步 ([d99e0ff](https://github.com/PolarisTime/Leo/commit/d99e0ff7acceeda4020742f639aafd6b43b4da46))

# [9.8.0](https://github.com/PolarisTime/Leo/compare/v9.7.2...v9.8.0) (2026-08-05)


### Features

* **print:** 物流对账单来源物流单分组头显示单据日期 ([8083474](https://github.com/PolarisTime/Leo/commit/808347456a378d090939433fc185170252550f8a))

## [9.7.2](https://github.com/PolarisTime/Leo/compare/v9.7.1...v9.7.2) (2026-08-05)


### Bug Fixes

* **print:** 物流对账单打印模板优化 ([2581337](https://github.com/PolarisTime/Leo/commit/25813372fc2a1da47c8e5f5deeaaf3c00346ff52))

## [9.7.1](https://github.com/PolarisTime/Leo/compare/v9.7.0...v9.7.1) (2026-08-05)


### Bug Fixes

* **print:** 通用打印模板适用于所有结算主体 ([e3ac9e3](https://github.com/PolarisTime/Leo/commit/e3ac9e368eb28d0b87edd4df8a2dca699187c38b))

# [9.7.0](https://github.com/PolarisTime/Leo/compare/v9.6.0...v9.7.0) (2026-08-05)


### Features

* **master:** 主数据改名级联同步引用表快照 ([6797bf5](https://github.com/PolarisTime/Leo/commit/6797bf55de9f20ad4029c2c2d55b7597c62fe75a))

# [9.6.0](https://github.com/PolarisTime/Leo/compare/v9.5.0...v9.6.0) (2026-08-05)


### Bug Fixes

* **statement:** 对账/入库来源主体一致性按 ID 判断 ([dc2f0d2](https://github.com/PolarisTime/Leo/commit/dc2f0d260a1d09a77243277fb3f4daec76a44c16))


### Features

* **company:** 结算主体改名级联同步引用表快照 ([a63830a](https://github.com/PolarisTime/Leo/commit/a63830ad27b229d6c760e74c04e3fed117fdc28a))

# [9.5.0](https://github.com/PolarisTime/Leo/compare/v9.4.0...v9.5.0) (2026-08-05)


### Features

* **print:** 登记生产物流对账单 PDF 打印模板 ([8d55ae7](https://github.com/PolarisTime/Leo/commit/8d55ae777e72603953718d1f04f8ab6a06e482df))

# [9.4.0](https://github.com/PolarisTime/Leo/compare/v9.3.0...v9.4.0) (2026-08-05)


### Features

* **print:** 物流对账单 PDF 分组打印 ([e92ca91](https://github.com/PolarisTime/Leo/commit/e92ca913cd2c18c9137e9d994b0b764c2f3312ae))

# [9.3.0](https://github.com/PolarisTime/Leo/compare/v9.2.2...v9.3.0) (2026-08-04)


### Bug Fixes

* **freight-statement:** 修复新建对账单结算校验 ([657fd88](https://github.com/PolarisTime/Leo/commit/657fd880bb7763b3fb154a053749f9421981fb38))
* **observability:** 补全未采样请求的追踪标识 ([825a6fb](https://github.com/PolarisTime/Leo/commit/825a6fbeb93286c1db6d4d9278ade18a77c4a18c))
* **print:** 打印字段补充 SQL 增加只读断言 ([8777b5d](https://github.com/PolarisTime/Leo/commit/8777b5d27de0cc1c2995b0a4876afdc46bc28019))
* **statement:** 修复新建客户对账单误执行结算校验 ([93da71f](https://github.com/PolarisTime/Leo/commit/93da71fc45092b291763ba3381757cdff3f15abf))


### Features

* **print:** 生产库手动打印模板迁移为文件托管 ([7bf4b0a](https://github.com/PolarisTime/Leo/commit/7bf4b0a402515c0fa6be80024bcf244a8e4337eb))

## [9.2.2](https://github.com/PolarisTime/Leo/compare/v9.2.1...v9.2.2) (2026-08-03)


### Bug Fixes

* **purchase-inbound:** 放宽多仓库入库表头约束 ([7082be4](https://github.com/PolarisTime/Leo/commit/7082be4cf17857abf85f67f80207e8fed1db80ce))

## [9.2.1](https://github.com/PolarisTime/Leo/compare/v9.2.0...v9.2.1) (2026-08-03)


### Bug Fixes

* **purchase-inbound:** 允许明细使用不同仓库 ([5d6d3c0](https://github.com/PolarisTime/Leo/commit/5d6d3c0dff9d33104997170247f0437cf5fb4817))

# [9.2.0](https://github.com/PolarisTime/Leo/compare/v9.1.0...v9.2.0) (2026-08-01)


### Features

* **print:** 支持切换销售订单明细合并模式 ([2d5e124](https://github.com/PolarisTime/Leo/commit/2d5e124d32bf87224224fe73838bd5eaf7dbec02))

# [9.1.0](https://github.com/PolarisTime/Leo/compare/v9.0.1...v9.1.0) (2026-08-01)


### Features

* **print:** 合并A4打印同款明细 ([78bfb99](https://github.com/PolarisTime/Leo/commit/78bfb9905e11c431215dd0292fdddc3fbcbae4aa))

## [9.0.1](https://github.com/PolarisTime/Leo/compare/v9.0.0...v9.0.1) (2026-08-01)


### Bug Fixes

* **api:** 修复标量响应导致的编码解析失败 ([b664a1a](https://github.com/PolarisTime/Leo/commit/b664a1a6845f38e5b97dd08309402aa3e945275d))

# [9.0.0](https://github.com/PolarisTime/Leo/compare/v8.4.0...v9.0.0) (2026-08-01)


* feat(api)!: 移除 V1 并统一 V2 契约 ([2834765](https://github.com/PolarisTime/Leo/commit/2834765840ae9d520a223adf896c2e064d4712c1))


### Bug Fixes

* **ci:** 更新 ArchUnit V2 冻结基线 ([3ca023d](https://github.com/PolarisTime/Leo/commit/3ca023d356b7444935f8cfc7406946412011020c))


### BREAKING CHANGES

* 移除所有未版本化 V1 API，客户端必须改用 /api/v2.0。

# [8.4.0](https://github.com/PolarisTime/Leo/compare/v8.3.5...v8.4.0) (2026-07-30)


### Features

* **purchase:** 新增采购订单提货清单预览接口 ([230cebc](https://github.com/PolarisTime/Leo/commit/230cebc1756de97d94a3b456af763d69fbf5b70f))

## [8.3.5](https://github.com/PolarisTime/Leo/compare/v8.3.4...v8.3.5) (2026-07-30)


### Bug Fixes

* **print:** 统一 PDF 文件名日期格式 ([781267d](https://github.com/PolarisTime/Leo/commit/781267d1930eeea6ee96a1214185de3dc70d80fd))

## [8.3.4](https://github.com/PolarisTime/Leo/compare/v8.3.3...v8.3.4) (2026-07-29)


### Bug Fixes

* **print:** 统一使用苹方字体生成PDF ([74ee082](https://github.com/PolarisTime/Leo/commit/74ee082debaf93734227baf3de2d5c19fec440f4))

## [8.3.3](https://github.com/PolarisTime/Leo/compare/v8.3.2...v8.3.3) (2026-07-27)


### Bug Fixes

* **master-data:** 修复客户项目关联查询 ([7368739](https://github.com/PolarisTime/Leo/commit/736873901a5637d1682ac3c2b25ae3e69a9988a7))

## [8.3.2](https://github.com/PolarisTime/Leo/compare/v8.3.1...v8.3.2) (2026-07-27)


### Bug Fixes

* **purchase:** 恢复采购入库全量审核校验 ([8ef57ba](https://github.com/PolarisTime/Leo/commit/8ef57baaf08cb87a567932c34f6b4b46a897d94a))

## [8.3.1](https://github.com/PolarisTime/Leo/compare/v8.3.0...v8.3.1) (2026-07-26)


### Bug Fixes

* **api:** 修复筛选参数冲突与术语数据 ([efdc0e2](https://github.com/PolarisTime/Leo/commit/efdc0e2c275e1ad0fabfe640e98044d274753157))

# [8.3.0](https://github.com/PolarisTime/Leo/compare/v8.2.3...v8.3.0) (2026-07-26)


### Features

* **api:** 增加物流对账汇总并收敛模块边界 ([6aa8c9d](https://github.com/PolarisTime/Leo/commit/6aa8c9de3c725ca49bffecbaaf7a97776645e743))
* **statement:** 恢复对账能力并收敛后端模块边界 ([006d5eb](https://github.com/PolarisTime/Leo/commit/006d5eb8ef8e05bde962e845e845f601a7f41c5f))

## [8.2.3](https://github.com/PolarisTime/Leo/compare/v8.2.2...v8.2.3) (2026-07-25)


### Bug Fixes

* **print:** 支持A4项目名称两行自动缩放 ([0006eb0](https://github.com/PolarisTime/Leo/commit/0006eb0c879bce5530fa24c14d06292f00a72394))

## [8.2.2](https://github.com/PolarisTime/Leo/compare/v8.2.1...v8.2.2) (2026-07-25)


### Bug Fixes

* **master:** 修复客户项目选项 ID 精度丢失 ([d852920](https://github.com/PolarisTime/Leo/commit/d852920492cdb44abf3dfe0bc51d85c355492c85))

## [8.2.1](https://github.com/PolarisTime/Leo/compare/v8.2.0...v8.2.1) (2026-07-25)


### Bug Fixes

* **logistics:** 允许保存未建档车辆车牌 ([ccdce9a](https://github.com/PolarisTime/Leo/commit/ccdce9a0a56b9ac53092845defb0c61dc808d66b))

# [8.2.0](https://github.com/PolarisTime/Leo/compare/v8.1.0...v8.2.0) (2026-07-22)


### Features

* **purchase:** 新增采购仓库历史推荐接口 ([bb4560a](https://github.com/PolarisTime/Leo/commit/bb4560ac6a853224ee293caf868a90e881dcc49d))

# [8.1.0](https://github.com/PolarisTime/Leo/compare/v8.0.6...v8.1.0) (2026-07-22)


### Features

* **print:** 统一打印导出文件命名 ([3623214](https://github.com/PolarisTime/Leo/commit/362321498dfd53340c4defeaa12c10462e8eb055))

## [8.0.6](https://github.com/PolarisTime/Leo/compare/v8.0.5...v8.0.6) (2026-07-22)


### Bug Fixes

* **workflow:** 增加单据保存并审核原子接口 ([9c93c52](https://github.com/PolarisTime/Leo/commit/9c93c527d67ec9ec229d4cc3cb8dd05f19a424ab))

## [8.0.5](https://github.com/PolarisTime/Leo/compare/v8.0.4...v8.0.5) (2026-07-22)


### Bug Fixes

* **print:** 修复 A4 PDF 车号关联 ([1630519](https://github.com/PolarisTime/Leo/commit/16305197eb86b217fd5b3231798967969ad78088))

## [8.0.4](https://github.com/PolarisTime/Leo/compare/v8.0.3...v8.0.4) (2026-07-21)


### Bug Fixes

* **purchase:** 移除采购入库混合结算阻断 ([b88d2dd](https://github.com/PolarisTime/Leo/commit/b88d2dd2b5e640e54b3b9d4d9d567f8c666f2cc1))

## [8.0.3](https://github.com/PolarisTime/Leo/compare/v8.0.2...v8.0.3) (2026-07-20)


### Bug Fixes

* **document:** 默认隐藏已删除单据 ([424aa80](https://github.com/PolarisTime/Leo/commit/424aa80f8c6c656a7c5dbbb6bd326994d339cf60))

## [8.0.2](https://github.com/PolarisTime/Leo/compare/v8.0.1...v8.0.2) (2026-07-20)


### Bug Fixes

* **backend:** 修复订单链路并收紧部署配置 ([71f87f4](https://github.com/PolarisTime/Leo/commit/71f87f4086d5b4254c4d07653d9b649ff91986ae))

## [8.0.1](https://github.com/PolarisTime/Leo/compare/v8.0.0...v8.0.1) (2026-07-20)


### Bug Fixes

* **sales:** 支持多仓库销售出库保存 ([e1bd30d](https://github.com/PolarisTime/Leo/commit/e1bd30d41b8270d7b4c6e88989d376ff58715cb4))

# [8.0.0](https://github.com/PolarisTime/Leo/compare/v7.0.0...v8.0.0) (2026-07-20)


* refactor(purchase)!: 收敛采购入库候选接口 ([084e5a5](https://github.com/PolarisTime/Leo/commit/084e5a5d720dfe3bbd78110b85f10bf35e7c1cd3))


### BREAKING CHANGES

* 采购订单候选接口由 /purchase-orders/import-candidates 改为 /purchase-orders/inbound-import-candidates，并移除 usage 参数及 /purchase-orders/prepayment-candidates。

# [7.0.0](https://github.com/PolarisTime/Leo/compare/v6.0.0...v7.0.0) (2026-07-19)


* feat(master)!: 基础资料编码统一使用雪花ID ([1fd59ff](https://github.com/PolarisTime/Leo/commit/1fd59ffa81b95be4e09ee7ead4f5dc4a558efdd1))
* refactor(master)!: 统一基础资料编码并移除部门管理 ([8ecf942](https://github.com/PolarisTime/Leo/commit/8ecf9421c6a864620a18e7b1169aac0640279f75))


### Bug Fixes

* **purchase:** 恢复采购入库新建保存接口 ([ea99f74](https://github.com/PolarisTime/Leo/commit/ea99f744424dfe63968f4ece18be51d2648aba18))


### Features

* **deploy:** 支持后端应用与依赖分离部署 ([53239d4](https://github.com/PolarisTime/Leo/commit/53239d477777c0c395b778b371877d3ab8c1ba9d))


### BREAKING CHANGES

* 基础资料创建必须提交后端签发且未过期的编码；部门管理 API、用户部门字段及数据库结构已移除。
* 基础资料新建和导入不再接受手工编码。

# [6.0.0](https://github.com/PolarisTime/Leo/compare/v5.1.0...v6.0.0) (2026-07-18)


* refactor(purchase)!: 移除逐件重量与入库拆分流程 ([5d28973](https://github.com/PolarisTime/Leo/commit/5d28973aaaf147898df27f4a4e7e036bce054b7e))


### BREAKING CHANGES

* 移除逐件重量 API、数据表和采购入库拆分批次接口。

# [5.1.0](https://github.com/PolarisTime/Leo/compare/v5.0.1...v5.1.0) (2026-07-18)


### Features

* **finance:** 新增财务概览并简化收付款 ([f633931](https://github.com/PolarisTime/Leo/commit/f633931ac9dce95fd094aa719d6f49b4d6da8ff2))

## [5.0.1](https://github.com/PolarisTime/Leo/compare/v5.0.0...v5.0.1) (2026-07-18)


### Bug Fixes

* **database:** 恢复已执行的 V76 迁移脚本 ([16c7ec9](https://github.com/PolarisTime/Leo/commit/16c7ec9b664e0604766a95948d4fced69048cb12))

# [5.0.0](https://github.com/PolarisTime/Leo/compare/v4.0.1...v5.0.0) (2026-07-18)


* refactor(api)!: 移除页面及附件水印能力 ([a42007a](https://github.com/PolarisTime/Leo/commit/a42007a816e684b842d7716c1438c3b865cc8a02))
* refactor(batch)!: 固定启用批号管理 ([2dfbdd7](https://github.com/PolarisTime/Leo/commit/2dfbdd75a9af59960eea8fc63421478c10498056))
* refactor(report)!: 移除报表模块 ([63c6a06](https://github.com/PolarisTime/Leo/commit/63c6a065c54cd303b1dbac140384a6915187189b))
* refactor(security)!: 全量切换纯 RBAC 并移除安全设置 ([dce6702](https://github.com/PolarisTime/Leo/commit/dce67021e0acf1bf6b7b4a77fa45e1dee9dc1413))
* refactor(security)!: 移除 RBAC 与 MCP 授权体系 ([49c71e5](https://github.com/PolarisTime/Leo/commit/49c71e5920d95606f88f5a8c9fcbb1a927f343da))
* refactor(security)!: 移除通用数据范围权限模型 ([569258b](https://github.com/PolarisTime/Leo/commit/569258b9f941c91545085e1952af0e4477fe893a))
* refactor(settings)!: 移除动态设置与公司初始化引导 ([7f65fa0](https://github.com/PolarisTime/Leo/commit/7f65fa03cac1f0c262135ba300391132b25fa2a4))
* refactor(settings)!: 移除默认税率 ([9a993e5](https://github.com/PolarisTime/Leo/commit/9a993e577e4f96a4c9d4471ee6c30a868b450111))
* refactor(system)!: 移除数据库备份与监控能力 ([075dc8b](https://github.com/PolarisTime/Leo/commit/075dc8b5eb0fd22be41181f0e45adf326bf6d74f))


### Bug Fixes

* **access-control:** 统一权限管理接口与授权边界 ([e74de70](https://github.com/PolarisTime/Leo/commit/e74de70899c479306f66611951b4e0624d58840b))
* **material:** 跳过一致商品并继续导入 ([867e15d](https://github.com/PolarisTime/Leo/commit/867e15db223650f19a474d8731471795f8f14252))


### Features

* **logistics:** 重构物流单与物流对账状态机 ([297d09f](https://github.com/PolarisTime/Leo/commit/297d09f09ab8666f23d07a72ca3ea5ad55ac98eb))
* **observability:** 完成审计与日志分区治理 ([7966b7a](https://github.com/PolarisTime/Leo/commit/7966b7aac96463507da55666757273f5ab754ad8))
* **observability:** 重构业务审计与日志基础设施 ([9066f55](https://github.com/PolarisTime/Leo/commit/9066f5583026e2a3224273cd438038439d1fa772))


### BREAKING CHANGES

* 删除系统设置、OSS 设置及 OOBE 公司初始化接口，旧前端和外部调用方需停止使用相关端点。
* 全量移除 jCasbin、角色权限、MCP 及安全中心，系统仅保留 JWT 身份认证。
* 商品 API 不再包含 batchNoEnabled，采购订单明细 batchNo 改为必填。
* 移除 inventory-report 与 io-report 后端接口、权限资源、菜单及打印模板。
* 公司设置、首次初始化和运行时配置不再包含 taxRate/defaultTaxRate 字段。
* 移除旧安全中心、API Key、动态编号及限流配置接口。
* 客户端运行时配置接口不再返回 ui.watermark 字段。
* 用户与角色接口不再提供 dataScope/dataScopes 字段，V84 删除 sys_role.data_scope 和 sys_user.data_scope，旧版后端无法直接回滚。
* 移除数据库管理相关后端接口、CLI 与定时备份配置。

## [4.0.1](https://github.com/PolarisTime/Leo/compare/v4.0.0...v4.0.1) (2026-07-15)


### Bug Fixes

* **system:** 修复系统参数加载并强化迁移门禁 ([24a08e3](https://github.com/PolarisTime/Leo/commit/24a08e3481710f22465f8fbc782764ecbf9145ff))

# [4.0.0](https://github.com/PolarisTime/Leo/compare/v3.1.2...v4.0.0) (2026-07-15)


* feat(finance)!: 重构财务为资金流水模式 ([f7a664f](https://github.com/PolarisTime/Leo/commit/f7a664fdfc72cde1d47d42ac894a34d27d677b33))
* feat(order-flow)!: 重构采购销售物流及财务单据流 ([3149a05](https://github.com/PolarisTime/Leo/commit/3149a05512b3f8e0a204efb6799e821a106b0123))


### Bug Fixes

* **purchase:** 修复采购逐件重量同步逻辑 ([6da9fee](https://github.com/PolarisTime/Leo/commit/6da9feeff4fb22aabed6e71601518921b4ac4cec))
* **purchase:** 完善采购全量入库及状态流转 ([5806cbc](https://github.com/PolarisTime/Leo/commit/5806cbc2fa1f4d68c0a2226bf9b4ba9cf4e6ae28))


### BREAKING CHANGES

* 删除旧采购财务、发票及资金冲销接口，原应收应付入口替换为资金流水。
* 移除采购退款单和供应商退款到账 API，采购完成、财务流及收票容量改用实际入库与通用收付款口径。

## [3.1.2](https://github.com/PolarisTime/Leo/compare/v3.1.1...v3.1.2) (2026-07-13)


### Bug Fixes

* **order:** 完善销售订单保护更新校验 ([cd576d9](https://github.com/PolarisTime/Leo/commit/cd576d9c3d9b721a8083863124729600b8d98999))

## [3.1.1](https://github.com/PolarisTime/Leo/compare/v3.1.0...v3.1.1) (2026-07-13)


### Bug Fixes

* **ci:** 补齐后端烟雾测试迁移目标 ([1b12d9b](https://github.com/PolarisTime/Leo/commit/1b12d9bff5b9a6528689a3a4b2f91e76e90892cf))
* **order:** 补齐源单下游校验与合同状态接口 ([7b9ae40](https://github.com/PolarisTime/Leo/commit/7b9ae407bc07f6bbbc54ef2261d5e8e92c9d4390))
* **order:** 避免新建单据触发下游校验 ([f75be34](https://github.com/PolarisTime/Leo/commit/f75be347801dd901a91a10bffd64ee9cf14f8a41))

# [3.1.0](https://github.com/PolarisTime/Leo/compare/v3.0.1...v3.1.0) (2026-07-13)


### Features

* **import:** 完善来源候选筛选与完成状态反审核 ([438be46](https://github.com/PolarisTime/Leo/commit/438be46601ee9889da6fa9a2f742de0b6850aac0))

## [3.0.1](https://github.com/PolarisTime/Leo/compare/v3.0.0...v3.0.1) (2026-07-13)


### Bug Fixes

* **identity:** 补充开发库身份与打印模板关联修复 ([0644e49](https://github.com/PolarisTime/Leo/commit/0644e49e31d337b33372a036a46acb445481afcf))
* **sales-order:** 允许导入完成采购订单 ([75fa42d](https://github.com/PolarisTime/Leo/commit/75fa42df7de560a96a71db95269d16b0f792919b))

# [3.0.0](https://github.com/PolarisTime/Leo/compare/v2.2.0...v3.0.0) (2026-07-13)


* feat(finance)!: 完善采购退款与结算闭环 ([7c1f0c4](https://github.com/PolarisTime/Leo/commit/7c1f0c4299aa83acb6203482d2b0a85aadd0f04f))


### Bug Fixes

* **flyway:** 补齐物流商编码检查约束 ([8f096c8](https://github.com/PolarisTime/Leo/commit/8f096c8270833c788a1c527508dad8bad77423c3))
* **purchase:** 修复采购入库审核后订单未自动完成 ([ebe813d](https://github.com/PolarisTime/Leo/commit/ebe813dc7124cd32f66b55a3c2583c538b303a81))


### Features

* **identity:** 完成全系统雪花稳定身份迁移 ([ac3ace1](https://github.com/PolarisTime/Leo/commit/ac3ace15e6a8b7d0d4878aa40230b87db533139f))
* **identity:** 完成生产稳定身份迁移发布 ([0c7225f](https://github.com/PolarisTime/Leo/commit/0c7225f2c9c56081a30a7dd9ac4e7fe1c326c2ab))
* **sales:** 新增销售订单交付核定流程 ([dd5488c](https://github.com/PolarisTime/Leo/commit/dd5488c6b9135303f591e91ebad15155c85f7b39))


### BREAKING CHANGES

* 物流单与物流对账单现在要求稳定 carrierCode；V18 迁移后旧版本服务无法继续写入缺少 carrier_code 的物流单。

# [2.2.0](https://github.com/PolarisTime/Leo/compare/v2.1.2...v2.2.0) (2026-07-10)


### Bug Fixes

* **cache:** 修复业务缓存巡检与失效机制 ([66fa4f0](https://github.com/PolarisTime/Leo/commit/66fa4f070b499d34bb26649349dbf21c4a61b94b))


### Features

* **api:** 物流商选项返回默认结算主体 ([fb6e364](https://github.com/PolarisTime/Leo/commit/fb6e3643be5b944da652ab812b84d2012999376c))

## [2.1.2](https://github.com/PolarisTime/Leo/compare/v2.1.1...v2.1.2) (2026-07-10)


### Bug Fixes

* **backend:** 修复安全边界与核心业务并发一致性 ([ec18ee8](https://github.com/PolarisTime/Leo/commit/ec18ee8f6d89438f7f6cb551d3118cf7fc9c7ba3))

## [2.1.1](https://github.com/PolarisTime/Leo/compare/v2.1.0...v2.1.1) (2026-07-10)


### Bug Fixes

* **api:** 保留软删除业务状态 ([1c84a57](https://github.com/PolarisTime/Leo/commit/1c84a57e8a30aca4de2ab029f689f363eb439016))
* **print:** 修复单据打印项目地址补齐 ([346f14f](https://github.com/PolarisTime/Leo/commit/346f14f57e1c9b778e81f69fc7a8b2e9cfb0cc5c))
* **print:** 修复销售单PDF项目地址与字号缩放 ([c5f6b7a](https://github.com/PolarisTime/Leo/commit/c5f6b7a6fab68918cd2241770e5f67e9078bed58))
* **print:** 调整A4打印模板项目名称换行 ([9922860](https://github.com/PolarisTime/Leo/commit/992286063134e6d671dd120cfcb0c616e45d3647))
* **purchase:** 修复采购逐件重量尾差分配 ([c8793d8](https://github.com/PolarisTime/Leo/commit/c8793d86a6911b28ab18ff9a5e8f222573e105f1))

# [2.1.0](https://github.com/PolarisTime/Leo/compare/v2.0.2...v2.1.0) (2026-07-09)


### Bug Fixes

* **attachment:** 兼容删除竞态下附件计数 ([943b595](https://github.com/PolarisTime/Leo/commit/943b595adf531e4f769b090a8cd512527d2f7441))
* **backend:** 统一软删除状态语义 ([08e319f](https://github.com/PolarisTime/Leo/commit/08e319fc56e04264810eca1fda790b650ea8e8a9))
* **cache:** 修复 BigDecimal 缓存序列化失败 ([5cb336c](https://github.com/PolarisTime/Leo/commit/5cb336c1acf8c61b3ec31e70c5c4df932e3f65c7))
* **material:** 增加商品资料重复校验 ([e5a6854](https://github.com/PolarisTime/Leo/commit/e5a68542eb8943ce17596a467ac07b68070cd017))
* **purchase:** 修复采购订单结束日期筛选漏单 ([76e0e6d](https://github.com/PolarisTime/Leo/commit/76e0e6d9765e9ee931feca8b0d87542350ebd978))
* **purchase:** 增加采购重量锁定校验提示 ([2989f0a](https://github.com/PolarisTime/Leo/commit/2989f0a0d14ae2a701f8ec74aa3714a05c274304))


### Features

* **document:** 支持通用单据费用与打印多明细区 ([781e610](https://github.com/PolarisTime/Leo/commit/781e610f713fc55e38cc2f7650d168e83fba83bd))
* **logistics:** 支持预出库提货与计划态重量同步 ([f074d7e](https://github.com/PolarisTime/Leo/commit/f074d7ebbf02afcce12ddeca06c37ae25c0c928b))
* **print-template:** 补齐页面级默认 PDF 模板 ([7fbfd0f](https://github.com/PolarisTime/Leo/commit/7fbfd0fe68416cff20e2f8a5bf75f4e63e1ccfe4))


### Reverts

* **document:** 回退单据费用与打印多明细区 ([a0a89fa](https://github.com/PolarisTime/Leo/commit/a0a89faa3c220d8e17e871d70787e881250fb14e))

## [2.0.2](https://github.com/PolarisTime/Leo/compare/v2.0.1...v2.0.2) (2026-07-08)


### Bug Fixes

* **backend:** 修复缓存序列化与部署发布问题 ([285f635](https://github.com/PolarisTime/Leo/commit/285f6359a5677168176387ce25c9d96e9c6aefa0))

## [2.0.1](https://github.com/PolarisTime/Leo/compare/v2.0.0...v2.0.1) (2026-07-07)


### Bug Fixes

* **attachment:** 兼容商品类别模块别名 ([a8d7308](https://github.com/PolarisTime/Leo/commit/a8d730869429a00b6215357b42c9f830acd72359))

# [2.0.0](https://github.com/PolarisTime/Leo/compare/v1.1.2...v2.0.0) (2026-07-06)


* refactor(api)!: 统一集合型接口复数命名 ([88e1a27](https://github.com/PolarisTime/Leo/commit/88e1a27132b5b900fe61eeb7f28953918a9f2c20))


### Bug Fixes

* **api:** 修复刷新后仪表盘缓存类型错误 ([ce49b0b](https://github.com/PolarisTime/Leo/commit/ce49b0b3ed7ed3859812afdb16be4948c27f47ee))
* **deploy:** 部署脚本 healthcheck 对齐生产 + 新增 systemd 守护单元 ([12053f1](https://github.com/PolarisTime/Leo/commit/12053f11cdb25a96319061bb899109046443cc96))
* **health:** 收敛 /health readiness 与 /version 放行 ([ac5bb2e](https://github.com/PolarisTime/Leo/commit/ac5bb2e9f5ab198531a3c100a34ed301134b3d47))


### Features

* **flyway:** 资源化内置打印模板 ([7bbb2af](https://github.com/PolarisTime/Leo/commit/7bbb2af8182d3369015d51236b5e58bb7920f085))


### BREAKING CHANGES

* 移除旧的单数集合型接口路径，调用方需要切换到 /options、/candidates、/grades 等新路径。

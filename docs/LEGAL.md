# 内容与隐私说明

白描是一个**阅读器**，不是漫画内容提供方。

## 内置内容源

正式构建只包含一个外部内容源：**MangaDex**，通过其公开 API 读取中文翻译章节。MangaDex 是一个由用户和汉化组上传漫画的社区平台，不是版权许可方。白描：

- 不托管、不缓存整部作品；
- 不提供或鼓励第三方盗版聚合站点；
- 不绕过登录、地区、付费或年龄限制；
- 保留作品、作者、汉化组与来源信息；
- 接受内容源的下架结果，并在产品层停止展示。

如你是权利人，请先通过 MangaDex 的举报/下架渠道处理对应上传内容。白描没有服务器端的内容副本可供删除；设备上的离线下载可随时在应用内清除。

## 演示内容

Debug 构建的“演示书库”及其封面、页面、作品名和作者均为测试而原创的虚构内容；人物、故事纯属虚构，如标题相似纯属巧合。演示源在 release 构建中不注册。

## 隐私

- 没有账号系统，不收集手机号、邮箱或个人身份信息。
- 书架、阅读进度、阅读历史、搜索历史、下载文件只保存在设备本地。
- 不使用广告、分析或崩溃统计 SDK。
- 加载远程封面/章节时，请求会直接发往 MangaDex；其隐私实践参阅 mangadex.org。
- 设置中可清除图片缓存、搜索记录、阅读记录与进度；卸载应用会删除全部本地数据（Android 系统备份被禁用）。

## 字体与开源许可

- 代码：MIT License（见 [LICENSE](../LICENSE)）。
- Baimiao Serif（Noto Serif SC 2.003 的改名子集）：SIL Open Font License 1.1（见 [licenses/OFL-BaimiaoSerif.txt](../licenses/OFL-BaimiaoSerif.txt)）。
- Material Icons：Apache License 2.0。
- Kotlin、Jetpack Compose、Room、Coil、Retrofit、OkHttp、WorkManager、kotlinx.serialization 等依赖遵循各自上游许可。

这不是法律意见。若计划在中国大陆或其他司法辖区商用或上架，请就内容授权、备案、未成年人保护和平台政策咨询专业法律顾问。

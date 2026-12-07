# yunshu-sms 云函数部署说明

供 YunshuAI-Api（Java 后端）通过 HTTP 调用 uniCloud 短信服务（个推短信）。
DCloud 短信没有独立 REST API，必须通过 uniCloud 云函数内 `uniCloud.sendSms` 调用，本函数即该桥接层。

> **新版说明（HBuilderX 3.91+）**：`uniCloud.sendSms` 无需再传 `smsKey` / `smsSecret`，由服务空间身份鉴权。云函数只需配置 appid 和签名密钥。

## 一、DCloud / uniCloud 控制台操作步骤

1. 登录 [uniCloud 控制台](https://unicloud.dcloud.net.cn)，进入本项目服务空间。
2. 左侧「短信服务」开通服务并**充值**（按条计费，约 0.045 元/条）。
3. 短信服务 -> 「签名管理」申请签名（测试期可直接用内置的「统一应用软件」测试签名）。
4. 短信服务 -> 「模板管理」创建模板：
   - 测试模板直接用 `uni_sms_test`，内容：`【统一应用软件】尊敬的用户，您的验证码是：${code}。5分钟内有效，请尽快验证。请勿泄漏您的验证码。`
   - 正式模板需提交审核，变量用 `${code}` 形式。
5. 测试期间未实名认证的手机号需在「白名单」中添加，否则报 4003。
6. （可选，增强安全）短信服务 -> 「安全配置」绑定本服务空间，绑定后只允许本空间调用 sendSms 接口。
7. 修改 `index.js` 顶部 `SIGN_SECRET` 为随机长字符串（与 Java 端 `smsSecret` 配置一致，用于 HMAC-SHA256 防盗刷签名校验）。
8. 在 HBuilderX 中右键 `yunshu-sms` 目录 -> 「上传部署」。
   - 要求 HBuilderX 3.91 及以上版本（旧版本需手动填 smsKey/smsSecret，已废弃）。
   - `package.json` 已关联 `uni-cloud-sms` 扩展库，上传时自动启用；未关联会报「不支持的模板ID」或「smsKey不可为空」。
9. uniCloud 控制台 -> 云函数 -> `yunshu-sms` -> 「云函数URL化」，绑定路径（如 `/http/yunshu-sms`），复制生成的 URL。

## 二、Java 端配置

由于已改为统一短信服务商切换方案，配置在 **apiVisible 管理面板 → 用户模块 → 短信配置** 中维护（smsType 选「个推短信（uniCloud）」），存储于 `typecho_allconfig` 表，实时生效：

| 配置项 | 字段名 | 说明 |
|---|---|---|
| 云函数URL化地址 | `smsCloudFunctionUrl` | 第 9 步复制的 URL 化地址 |
| 调用鉴权密钥 | `smsSecret` | 与 `index.js` 中 `SIGN_SECRET` 完全一致（HMAC-SHA256 签名密钥，与 uniCloud 的 smsKey/smsSecret 无关） |
| 默认短信模板ID | `smsDefaultTemplateId` | 默认 `uni_sms_test`，正式环境换成已审核模板 |

`application.properties` 中 `unicloud.sms.*` 一节作为 fallback，仅当数据库对应字段为空时使用。

## 三、接口

短信发送复用原有统一接口，smsType=3 时走个推通道：

- `POST /typechoUsers/sendSMS?phone=13800000000&area=+86` —— 发送验证码（注册/登录/找回密码等场景通用，59 秒同 IP 防刷）
- `GET /typechoUsers/selfDeleteSendCode` —— 账号注销身份验证短信
- `POST /sms/sendCode?phone=13800000000` —— 独立发送 6 位验证码（同号 1 分钟 1 条）
- `POST /sms/verifyCode?phone=...&code=...` —— 校验验证码
- `POST /sms/sendTemplate` —— 发送任意模板短信（需管理员权限），params 为 JSON：`{"phone":"138...","templateId":"uni_sms_test","data":{"code":"123456"}}`

## 四、返回值

云函数统一返回 `{code, msg}`：`code=0` 成功；其余为 uniCloud 短信 errCode
（1001 参数校验失败 / 4000 参数错误 / 4001 templateId 错误 / 4003 白名单校验失败 / 5000、5001 服务错误；40001 为本函数签名校验失败）。

## 五、新旧版差异

| 项目 | 旧版（HBuilderX < 3.91） | 新版（HBuilderX 3.91+） |
|---|---|---|
| uniCloud.sendSms 参数 | 需传 `smsKey` / `smsSecret` | 不需要，服务空间鉴权 |
| 云函数配置 | APPID + SMS_KEY + SMS_SECRET + SIGN_SECRET | APPID + SIGN_SECRET |
| 鉴权方式 | smsKey/smsSecret（控制台获取） | 服务空间身份（控制台绑定） |
| 防盗刷 | HMAC-SHA256 签名（保留） | HMAC-SHA256 签名（保留） |

`SIGN_SECRET` 是云函数 URL 化后 Java 后端调用时的防盗刷签名密钥，**不是** uniCloud 的 smsKey/smsSecret，两者概念不同，新版仍需保留。

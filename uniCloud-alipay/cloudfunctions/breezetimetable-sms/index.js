'use strict';
/**
 * 个推短信(uniCloud 短信服务)云函数
 * 供自建 Java 后端通过云函数 URL 化调用,内部调用 uniCloud.sendSms 发送模板短信
 *
 * 安全说明:
 * 1. URL 化后该函数公网可访问,调用需携带 HMAC-SHA256 签名,密钥需与 Java 后端
 *    (typecho_allconfig 表 smsSecret 字段,或 application.properties 中 unicloud.sms.secret)保持一致,
 *    防止被第三方盗刷(每次调用都计费)
 * 2. 自 HBuilderX 3.91 起,uniCloud.sendSms 无需再传 smsKey/smsSecret,平台通过服务空间身份鉴权。
 *    云函数 package.json 已关联 uni-cloud-sms 扩展库。未关联扩展库时会报"不支持的模板ID"或"smsKey不可为空"。
 *
 * 签名算法(与 Java 后端 SmsServiceImpl 保持一致):
 *   sign = hex( HmacSHA256(secret, phones + templateId + timestamp) )
 *   phones 为逗号拼接的手机号字符串,timestamp 为毫秒时间戳,允许 5 分钟误差
 *
 * 请求参数(POST JSON 或 GET query):
 *   phone      手机号,多个用英文逗号分隔(群发)
 *   templateId 短信模板ID,如 uni_sms_test
 *   data       模板变量对象,如 {"code":"123456"}
 *   timestamp  毫秒时间戳
 *   sign       HMAC-SHA256 签名
 */

// ===================== 需要手动配置的项 =====================
// DCloud 应用 appid(manifest.json 中的 appid)
const APPID = 'NAF1986C7'
// 与 Java 后端 smsSecret 保持一致的签名密钥(用于 HMAC-SHA256 防盗刷校验)
// 注意:此为云函数 URL 化后的调用方鉴权密钥,与 uniCloud.sendSms 的 smsKey/smsSecret 无关
const SIGN_SECRET = 'K8mZ2qW7nR4tY9pL6vC3xH5sD1fG8j'
// 签名允许的时间误差(毫秒)
const SIGN_EXPIRE = 5 * 60 * 1000
// ===========================================================

const crypto = require('crypto')

function hmacSha256Hex(secret, content) {
  return crypto.createHmac('sha256', secret).update(content, 'utf8').digest('hex')
}

exports.main = async (event, context) => {
  // 兼容两种调用方式:
  // 1. URL化 HTTP 触发(本函数的实际使用场景,Java后端调用):
  //    参数在 event.body(JSON字符串,可能base64编码)或 event.queryStringParameters(GET查询参数)中
  // 2. uniCloud.callFunction 直接调用(本地/客户端调试):参数直接在 event 上
  let params = event
  if (event && event.httpMethod) {
    params = Object.assign({}, event.queryStringParameters)
    if (event.body) {
      let bodyStr = event.body
      if (event.isBase64Encoded) {
        bodyStr = Buffer.from(bodyStr, 'base64').toString('utf8')
      }
      try {
        const bodyJson = JSON.parse(bodyStr)
        params = Object.assign(params, bodyJson)
      } catch (e) {
        return { code: 40000, msg: '请求体格式错误,需为JSON' }
      }
    }
  }

  const { phone, templateId, data, timestamp, sign } = params

  // 1. 参数校验
  if (!phone || typeof phone !== 'string') {
    return { code: 1001, msg: 'phone 不能为空' }
  }
  if (!templateId || typeof templateId !== 'string') {
    return { code: 1001, msg: 'templateId 不能为空' }
  }
  if (!timestamp || !sign) {
    return { code: 1001, msg: '缺少签名参数' }
  }

  // 2. 签名校验(防URL泄露被刷)
  const now = Date.now()
  const ts = Number(timestamp)
  if (!ts || Math.abs(now - ts) > SIGN_EXPIRE) {
    return { code: 40001, msg: '签名已过期' }
  }
  const expectSign = hmacSha256Hex(SIGN_SECRET, phone + templateId + timestamp)
  if (sign !== expectSign) {
    return { code: 40001, msg: '签名校验失败' }
  }

  // 3. 调用 uniCloud.sendSms
  // 自 HBuilderX 3.91 起,无需传 smsKey/smsSecret,由服务空间身份鉴权
  try {
    const smsParams = {
      appid: APPID,
      templateId: templateId,
      data: data && typeof data === 'object' ? data : {}
    }
    // 单个手机号用 phone,多个用 phoneList
    const phoneArr = phone.split(',').map(p => p.trim()).filter(p => p)
    if (phoneArr.length === 1) {
      smsParams.phone = phoneArr[0]
    } else {
      smsParams.phoneList = phoneArr
    }
    await uniCloud.sendSms(smsParams)
    // uniCloud.sendSms 成功返回 {errCode:0, errMsg:""},未抛出即视为成功
    return { code: 0, msg: '' }
  } catch (e) {
    // 失败 errCode: 1001 参数校验失败 / 4000 参数错误 / 4001 templateId错误 /
    // 4003 白名单校验失败(测试期未实名号码需加白名单) / 5000,5001 服务错误
    return { code: e.errCode || 5000, msg: e.errMsg || e.message || '短信发送失败' }
  }
}

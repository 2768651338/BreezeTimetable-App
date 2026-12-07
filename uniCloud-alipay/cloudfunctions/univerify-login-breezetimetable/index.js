'use strict';
/**
 * 一键登录(univerify)云函数
 * 供自建 Java 后端通过云函数 URL 化调用,用 access_token + openid 换取用户手机号
 *
 * 安全说明:
 * 1. URL 化后该函数公网可访问,调用需携带 HMAC-SHA256 签名,密钥需与 Java 后端
 *    application.properties 中的 univerify.secret 保持一致,防止被第三方盗刷(每次调用都计费)
 * 2. apiKey/apiSecret 请在 DCloud 开发者中心(https://dev.dcloud.net.cn)应用详情中获取,
 *    填入下方常量后重新上传部署
 *
 * 签名算法(与 Java 后端保持一致):
 *   sign = hex( HmacSHA256(secret, access_token + openid + timestamp) )
 *   指定允许的 appid 时，签名内容在 timestamp 后追加 ':' + appid；未指定时兼容校园旧客户端。
 *   timestamp 为毫秒时间戳,允许 5 分钟误差
 */

// ===================== 需要手动配置的项 =====================
// DCloud 应用 appid(manifest.json 中的 appid)
const APPID = 'NAF1986C7'
const ALLOWED_APPIDS = new Set([APPID, 'NAF1986C7'])
// apiKey/apiSecret:新版 uniCloud 已不再必填(本函数 package.json 已关联 uni-cloud-verify 扩展库)。
// 若你的 uniCloud 版本较旧仍提示缺少 apiKey,再到 DCloud 开发者中心 -> 应用详情获取并填入
const API_KEY = ''
const API_SECRET = ''
// 与 Java 后端 application.properties 中 univerify.secret 保持一致的签名密钥
const SIGN_SECRET = 'c7f3a9d2e8b4c6017f5a3d9e2b8c4a6d0e1f7b3c9a5d8e2f4b6c0a1d3e5f7b9c'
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

  const { access_token, openid, timestamp, sign, appid } = params
  const selectedAppId = appid === undefined ? APPID : appid
  if (typeof selectedAppId !== 'string' || !ALLOWED_APPIDS.has(selectedAppId)) {
    return { code: 40006, msg: '不支持的一键登录应用' }
  }

  // 1. 参数校验
  if (!access_token || !openid) {
    return { code: 40001, msg: '缺少 access_token 或 openid 参数' }
  }
  if (!SIGN_SECRET) {
    return { code: 40002, msg: '云函数未配置签名密钥,请联系管理员' }
  }
  if (!timestamp || !sign) {
    return { code: 40003, msg: '签名校验失败' }
  }

  // 2. 时间戳防重放校验
  const now = Date.now()
  const reqTime = Number(timestamp)
  if (!reqTime || Math.abs(now - reqTime) > SIGN_EXPIRE) {
    return { code: 40004, msg: '签名已过期' }
  }

  // 3. HMAC-SHA256 签名校验
  const signedContent = access_token + openid + timestamp + (appid === undefined ? '' : ':' + selectedAppId)
  const expectSign = hmacSha256Hex(SIGN_SECRET, signedContent)
  const submittedSign = String(sign).toLowerCase()
  if (!/^[0-9a-f]{64}$/.test(submittedSign) ||
      !crypto.timingSafeEqual(Buffer.from(expectSign, 'hex'), Buffer.from(submittedSign, 'hex'))) {
    return { code: 40005, msg: '签名校验失败' }
  }

  // 4. 换取手机号
  try {
    const params = {
      appid: selectedAppId,
      provider: 'univerify',
      access_token: access_token,
      openid: openid
    }
    // 仅在配置了 apiKey/apiSecret 时携带(兼容旧版 uniCloud;新版关联 uni-cloud-verify 扩展库后无需填写)
    if (API_KEY && API_SECRET) {
      params.apiKey = API_KEY
      params.apiSecret = API_SECRET
    }
    const res = await uniCloud.getPhoneNumber(params)
    // res 示例:{ code: 0, success: true, phoneNumber: '13800138000' }
    if (res && (res.code === 0 || res.code === '0') && res.phoneNumber) {
      return { code: 0, msg: 'success', phoneNumber: res.phoneNumber }
    }
    return {
      code: res && res.code !== undefined ? res.code : 50001,
      msg: (res && (res.message || res.msg)) || '获取手机号失败'
    }
  } catch (e) {
    return { code: 50002, msg: '获取手机号异常:' + (e.message || e) }
  }
}

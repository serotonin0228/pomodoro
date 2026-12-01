// Pin the browser client. The page holds the temporary sign-in session only in memory.

const form = document.querySelector('#login')
const consent = document.querySelector('#consent')
const status = document.querySelector('#status')
const submit = form.querySelector('button')
const buttons = consent.querySelectorAll('button')
const authorizationId = new URL(location.href).searchParams.get('authorization_id')

function parseChatGPTCallback(value) {
  const url = new URL(value)
  if (url.origin !== 'https://chatgpt.com' || url.username || url.password || url.hash ||
      !/^\/(connector_platform_oauth_redirect|connector\/oauth\/[A-Za-z0-9_-]+)$/.test(url.pathname)) {
    throw new Error('Invalid ChatGPT callback')
  }
  return url
}

async function initialize() {
  // Supabase issues an opaque authorization ID used as a URL path segment by the SDK.
  if (window.top !== window.self || !authorizationId || !/^[a-z0-9_-]+$/i.test(authorizationId)) {
    status.textContent = '请从 ChatGPT 的番茄钟连接发起授权。'
    return
  }
  const [{ createClient }, { projectUrl, publishableKey, chatgptCallback }] = await Promise.all([
    import('https://esm.sh/@supabase/supabase-js@2.119.2?bundle'),
    import('./config.js'),
  ])
  let requestedCallback = chatgptCallback ? parseChatGPTCallback(chatgptCallback) : null
  const supabase = createClient(projectUrl, publishableKey, {
    auth: { persistSession: false, autoRefreshToken: false, detectSessionInUrl: false },
  })

  function returnToChatGPT(url) {
    const redirect = parseChatGPTCallback(url)
    if (requestedCallback && redirect.pathname !== requestedCallback.pathname) {
      throw new Error('Unexpected callback')
    }
    location.replace(redirect.href)
  }

  form.hidden = false
  status.textContent = '请用番茄钟 App 中的同步账号登录。'
  form.addEventListener('submit', async (event) => {
    event.preventDefault()
    submit.disabled = true
    try {
      const inputs = new FormData(form)
      const { data: auth, error: signInError } = await supabase.auth.signInWithPassword({
        email: String(inputs.get('email')).trim(),
        password: String(inputs.get('password')),
      })
      form.elements.namedItem('password').value = ''
      if (signInError) {
        status.textContent = '登录失败。请检查账号、密码和邮箱确认状态。'
        return
      }
      const { data, error } = await supabase.auth.oauth.getAuthorizationDetails(authorizationId)
      if (error) throw error
      if (!('authorization_id' in data)) {
        returnToChatGPT(data.redirect_url)
        return
      }
      const callback = parseChatGPTCallback(data.redirect_uri)
      if (callback.search || (requestedCallback && callback.href !== requestedCallback.href)) {
        throw new Error('Unrecognized redirect')
      }
      requestedCallback = callback
      document.querySelector('#account').textContent = `当前账号 ${auth.user.email ?? ''}`
      form.hidden = true
      consent.hidden = false
      status.textContent = '请确认是否允许 ChatGPT 读取此账号的专注数据。'
    } catch {
      status.textContent = '授权请求无效。请回到 ChatGPT 重新发起连接。'
    } finally {
      submit.disabled = false
    }
  })

  for (const button of buttons) {
    button.addEventListener('click', async () => {
      buttons.forEach((item) => { item.disabled = true })
      try {
        const { data, error } = button.id === 'allow'
          ? await supabase.auth.oauth.approveAuthorization(authorizationId, { skipBrowserRedirect: true })
          : await supabase.auth.oauth.denyAuthorization(authorizationId, { skipBrowserRedirect: true })
        if (error) throw error
        returnToChatGPT(data.redirect_url)
      } catch {
        status.textContent = '暂时无法完成授权，请重试。'
        buttons.forEach((item) => { item.disabled = false })
      }
    })
  }
}

initialize().catch(() => {
  status.textContent = '授权页加载失败。请检查网络后刷新页面。'
})

# 用 ChatGPT 查询番茄钟专注数据

[项目首页](../README.zh-CN.md) · [Supabase 同步配置](README.zh-CN.md)

MCP 读取已通过番茄钟云同步保存的专注历史。它提供两项工具：

- `summarize_focus` 汇总指定时间范围的专注时长、已保存的专注次数和按专注事项分组的时长。重叠的专注时段只计一次，提前结束后保存的专注也计为一次。
- `list_focus_sessions` 分页查看专注记录，包含查询范围内的实际时长、原始起止时间、计时方式和专注事项。分页时用返回的 `nextOffset` 继续查询。

两个工具都可用 `task` 按事项名称筛选。省略表示查询所有专注，传 `null` 只查询未填写事项的记录。之前使用的 `focusTag` 参数仍可用。修改或清空记录里的事项后，云同步完成即可查到最新内容。输入使用带时区偏移的 ISO 8601 时间，起点包含、终点排除，回复的时间戳使用 UTC。单次查询最多覆盖 366 天。开始、暂停、继续和结束均在番茄钟内操作。OAuth 访问令牌也只能通过受限接口读到当前授权账号的历史。原始工作区、曲库、音频以及工作区写入受独立的数据库策略保护。断网时还未同步的记录，要等 App 恢复同步后才能查到。

## 维护者准备

1. 先配置 [番茄钟的 Supabase 同步](README.zh-CN.md)。在项目上应用 [只读 MCP 数据库迁移](migrations/20261130011801_pomodoro_mcp_read_only.sql)，、[旧版项目字段迁移](migrations/20261130030606_pomodoro_focus_tags.sql)和[专注事项迁移](migrations/20261203133121_pomodoro_focus_tasks.sql)，再部署 `supabase/functions/pomodoro-mcp`。函数 URL 为 `https://YOUR_PROJECT_REF.supabase.co/functions/v1/pomodoro-mcp`。网关的 `verify_jwt` 关闭是为了允许 OAuth 发现请求，函数自身验证 JWT 签名、发行者和资源 audience，数据库还会核对活跃会话及未撤销的授权。
2. 在 Supabase Dashboard 的 **Authentication → OAuth Server** 启用 OAuth 2.1，并确认项目有活跃的非对称 JWT 签名密钥。保留现有邮箱验证所需的站点配置。部署 [授权页](../docs/mcp-consent/) 到自己的 HTTPS 网站，在同目录把 `config.example.js` 复制为 `config.js`，填入项目 URL、公开 publishable key 和 ChatGPT 提供的准确回调。授权页登录时直接请求该 Supabase 项目，并在用户确认后继续 OAuth 流程。
3. 把 OAuth Server 的 **Authorization Path** 配置为该授权页的路径。Supabase 会把它拼接在 **Authentication → URL Configuration → Site URL** 后。若使用独立授权站点，先确认现有注册邮件跳转仍能正常使用。
4. 在 ChatGPT 的 **Plugins → 添加自定义 MCP 服务器** 中填入函数 URL，使用 **OAuth**。从界面复制准确的回调 URI。在 Supabase OAuth Server 注册一个专用于此 MCP 的 OAuth 客户端，填入该回调，并按 ChatGPT 的连接设置填入 Client ID 和 Client Secret。回调可能是 `https://chatgpt.com/connector/oauth/<callback_id>` 或旧版稳定回调。将该客户的 UUID 与资源绑定，示例中的 UUID 和 URL 都要替换为自己的值：

   ```sql
   insert into private.pomodoro_mcp_clients (client_id, resource_url)
   values (
     '00000000-0000-0000-0000-000000000000',
     'https://YOUR_PROJECT_REF.supabase.co/functions/v1/pomodoro-mcp'
   );
   ```

5. 在 Supabase **Authentication → Hooks** 配置 **Custom Access Token Hook** 为 `private.pomodoro_mcp_token_hook`，让已绑定的 OAuth 客户端收到专用于本 MCP 的 audience。普通番茄钟 App 的登录令牌沿用原 audience。如果现有项目已经用了自定义 token hook，应合并逻辑并验证原有声明，再启用连接。
6. 在 ChatGPT 发起连接，浏览器授权页使用番茄钟 App 里的同一账号登录，确认只读授权。打开一个对话选中 Pomodoro 后，可试问「查一下最近七天的专注时长和次数，按北京时间算」。如需停止访问，可在 Supabase 撤销此 OAuth 授权，或移除该客户端的资源绑定。

自定义 MCP 的添加入口取决于 ChatGPT 套餐和工作区权限。当前接入方式使用 ChatGPT 的插件连接入口，安卓侧可继续使用现有版本。授权页只使用公开客户端 key，OAuth 客户端密钥交给 ChatGPT 连接配置保存。

参考 [ChatGPT 自定义 MCP](https://help.openai.com/en/articles/12584461-connecting-custom-mcp-servers-in-chatgpt) 和 [Supabase OAuth 2.1](https://supabase.com/docs/guides/auth/oauth-server/getting-started)。

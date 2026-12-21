# 助手回答的停止与恢复

已有库升级前使用 PostgreSQL 客户端执行 `psql -1 -v ON_ERROR_STOP=1 -f sql/assistant-generation.sql`，连接参数使用目标环境配置。新建库直接使用 `sql/schema.sql`。迁移不改写历史正文，原记录默认标为 COMPLETED。

## 生命周期

- 创建回答时，在短事务内锁定会话，保存问题和 GENERATING 占位消息。同一会话同时只允许一个任务，每位用户默认最多三个任务。
- 每次生成有独立的 runId。页面通过 GET `/api/assistant/chat/streams/{runId}` 重新订阅。首帧包含全文快照，后续增量使用 UTF-16 字符偏移。关闭页面、刷新、切换会话只解除订阅。
- POST `/api/assistant/chat/stop` 传 sessionId 和 runId。服务端冻结已生成文本，发出取消信号，提交 STOPPED 后返回。重复请求返回已有终态。停止前尚未生成文字时仍会显示已停止。
- 重新生成传 retryMessageId，复用原问题并新增一条回答。界面保留未完成记录，模型上下文和摘要排除未完成的回答及没有成功回答的问题。
- 生成失败标记为 FAILED。等待人工确认的图快照在恢复成功、主动停止或取消确认时消费。失败后可以再次提交确认。

## 运行限制

生成缓冲区在单个后端进程内。现阶段用单实例部署。后台继续生成会消耗模型额度。取消信号不保证上游服务立即停止计费。

配置前缀为 `doctrace.assistant.generation`。默认 max-concurrent-per-user 为 3，max-duration 为 10m。每 2 秒检查一次，正文变化时按 flush-interval（10s）保存，最后一个订阅断开时尝试立即保存。无正文变化时按 heartbeat-interval（30s）更新心跳。

正常关停尽量保存并标为 INTERRUPTED。进程异常退出后只能恢复最近已落库的文字。服务每 30 秒检查一次超过 stale-timeout（120s）的任务，标为 INTERRUPTED，用户可重新生成。调整时应让过期时间大于心跳和保存间隔，并留出数据库延迟余量。

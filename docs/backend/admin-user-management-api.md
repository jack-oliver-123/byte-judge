# B 端普通用户管理接口（规格 005）

所有接口挂在网关 `/api/v1/admin/users/**` 下，仅管理员角色可访问；服务端逐请求重核验会话身份，
不接受 `X-User-*` 身份头代替会话。统一响应包 `{code,data,message,requestId,serverTime}`，成功
`code=0`。写接口需要 CSRF token；所有响应带 `Cache-Control: no-store`。

## 数据约定

- 用户号为十进制字符串；`createdAt`/`updatedAt` 为 UTC ISO-8601（例如 `2026-12-09T02:03:04.123Z`）。
- `status` 为 `NORMAL` / `DISABLED`；列表、详情只返回 `role=user` 的账户。
- `nickname`、`phone` 可空，空值在响应中为 `null`。
- 掩码 `phoneMasked`：空手机号返回 `null`；长度 ≤7 全部 `*`；否则保留至多前 3 后 4 位，
  中间逐位 `*` 且至少遮一位（例如 `138****5678`）。
- 完整手机号只由 `POST /{id}/phone` 返回，任何列表/详情/日志/审计均不包含它。

## 1. POST `/api/v1/admin/users/search`

JSON body（字段全部可选，空白字符串等价于未提供；未知字段、重复键、类型强转一律 400/40000）：

| 字段 | 类型 | 规则 |
| --- | --- | --- |
| `id` | string | 十进制精确匹配 |
| `phone` | string | 归一化完整号码精确匹配；一个可选前置 `+`，其后 7～15 位数字 |
| `nickname` | string | 字面包含，`%`、`_`、`!` 转义；不做大小写折叠 |
| `accountKeyword` | string | 先转小写，再按字面包含，`%`、`_`、`!` 转义 |
| `status` | string | `NORMAL` / `DISABLED` 精确 |
| `pageNum` | integer | ≥1，默认 1；越界页返回空数组 |
| `pageSize` | integer | 仅 10/20/50，默认 20 |

非空条件取 AND；排序固定 `createdAt DESC, id DESC`。响应 `data`：

```json
{
  "items": [
    {
      "id": "123456789",
      "account": "student_01",
      "nickname": "张三",
      "phoneMasked": "138****5678",
      "status": "NORMAL",
      "createdAt": "2026-12-09T02:03:04.123Z",
      "updatedAt": "2026-12-09T02:03:04.123Z"
    }
  ],
  "total": 1,
  "pageNum": 1,
  "pageSize": 20
}
```

`total` 始终存在，且用与列表完全相同的条件计算。带 `phone` 条件的成功查询写一条
`auth_audit / ADMIN_ACCESS / SUCCESS`（固定分类 `USER_PHONE_SEARCH`，不记录号码文本）。

## 2. GET `/api/v1/admin/users/{id}`

响应 `data` 与上面单个 `items` 元素字段完全一致，**不含完整手机号**。
目标是管理员或不存在时统一 404/40400。

```json
{
  "id": "123456789",
  "account": "student_01",
  "nickname": "张三",
  "phoneMasked": "138****5678",
  "status": "NORMAL",
  "createdAt": "2026-12-09T02:03:04.123Z",
  "updatedAt": "2026-12-09T02:03:04.123Z"
}
```

## 3. POST `/api/v1/admin/users/{id}/phone`

请求体 `{"reason":"<1～100 个 Unicode 码点，去首尾空白后>"}`，用途必填。
先成功写入 `admin_user_audit / PHONE_REVEAL / SUCCESS`（`reason` 保留用户填写的用途），再返回。
未设置手机号时 `phone` 为 `null`，同样写审计。响应 `data`：

```json
{ "id": "123456789", "phone": "<完整手机号；未设置时为 null>" }
```

每次调用都会记审计；响应头 `Cache-Control: no-store`，日志与请求号不记录完整号码。

## 4. PUT `/api/v1/admin/users/{id}/status`

请求体 `{"status":"DISABLED"}` 或 `{"status":"NORMAL"}`，无理由字段，状态必填。

- 幂等：当前已是目标状态时直接返回当前状态，不写库、不写审计、不推进 `auth_epoch`。
- 真实变化：同一事务内更新 `status`；禁用时 `auth_epoch` 递增一次，写一条
  `admin_user_audit / DISABLE 或 ENABLE / SUCCESS`。恢复不回退 `auth_epoch`，旧会话仍需重新登录。
- 并发重复设置只有一次产生写副作用，另一条按幂等成功返回。

响应 `data`：

```json
{ "id": "123456789", "status": "DISABLED" }
```

禁用后下一次受保护请求由 `IdentityRevalidator` 依据权威账户状态拒绝并写会话墓碑。

## 错误

沿用既有码，不新增业务码：400/40000 参数非法；401/40100 未登录或会话失效；
403/40300 非管理员；403/40301 CSRF；404/40400 目标不存在或为管理员；
503/50300 依赖不可用。审计表只追加，本切片不提供删除或修改审计的接口。

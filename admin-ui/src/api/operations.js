import { getToken, removeToken } from '@/utils/auth'
let redirectingToLogin = false
const messages={
 IP_DELETED:'该 IP 已移入已删除列表，请先恢复。',INVALID_CONTENT_ID:'编码只能使用英文字母、数字、下划线或短横线，最长 32 位。',
 BRAND_IP_LINKED_TO_SHOP_PRODUCTS:'此品牌 IP 已关联商品，请在商品管理中解除关联后再删除草稿。',
 SHOP_PRODUCT_DUPLICATE:'该商品 ID 已使用。',SHOP_VERSION_CONFLICT:'商品已被其他人修改，请读取最新商品。',SHOP_PRODUCT_NOT_FOUND:'商品不存在或已删除。',SHOP_BRAND_IP_NOT_FOUND:'所选品牌 IP 已不存在，请刷新后重新选择品牌。',
 ASSET_TYPE_MISMATCH:'图集和原声需分别选择正确的素材类型。',ANIMATION_EDITING_DISABLED:'当前环境未开放动画编辑。',INVALID_ANIMATION_TIMELINE:'请检查逐帧时间轴和总时长。',INVALID_ANIMATION_AUDIO:'请选择单音轨 AAC/M4A 文件。',ANIMATION_AUDIO_DURATION_MISMATCH:'原声时长与动画时长相差超过 100 毫秒。',AUDIO_VALIDATOR_UNAVAILABLE:'服务端暂时无法校验音频，请联系管理员。',

 IP_NORMAL_EXPRESSION_REQUIRED:'请上传并上架「正常」表情图。',IP_CITY_REQUIRED:'请先填写所属城市。',IP_COVER_REQUIRED:'请先上传 IP 封面。',EXPRESSION_STATES_REQUIRED:'请保留全部标准表情状态。',EXPRESSION_ID_IMMUTABLE:'表情 ID 不可修改，请刷新后重试。',CHARACTER_NOT_FOUND:'该 IP 不存在或已被删除。',IP_HISTORY_NOT_FOUND:'找不到此 IP 的历史版本。',INVALID_IP_ACTION:'不支持的 IP 操作。',

 ADMIN_LOGIN_REQUIRED:'登录已失效，请重新登录。',ADMIN_PERMISSION_DENIED:'当前账号没有操作权限。',CONTENT_VERSION_CONFLICT:'内容已被其他操作更新，请刷新后重新编辑。',IDEMPOTENCY_CONFLICT:'这次操作的内容已变化，请刷新后重试。',FREE_DEFAULT_APPEARANCE_REQUIRED:'每个角色必须设置一套可领取的免费默认造型。',INVALID_ASSET_ID:'有素材槽位尚未选择图片，请补齐后再预览或发布。',ASSET_NOT_FOUND:'找不到引用的素材，请重新选择。',ASSET_UNAVAILABLE:'素材缺失或已损坏，请重新上传并替换引用。',ASSET_STILL_REFERENCED:'素材仍被草稿、发布历史或有效预览引用，不能移除。',ASSET_LICENSE_REQUIRED:'请填写原声来源与授权说明。',ASSET_LICENSE_TOO_LONG:'素材说明不能超过 500 字。',ASSET_SIZE_INVALID:'请上传非空且不超过 10 MB 的图片。',ASSET_DIMENSIONS_INVALID:'图片尺寸超过限制，请先生成适合展示的优化文件。',ASSET_FORMAT_UNSUPPORTED:'请选择 PNG、JPEG 或 WebP 图片。',PUBLIC_UPLOAD_FORMAT_UNSUPPORTED:'图片请使用 PNG、JPEG 或 WebP，视频请使用 MP4。',ASSET_CORRUPT:'无法读取该图片，请检查文件后重新上传。',INVALID_ANIMATION_GRID:'图集的行列、帧数或图片尺寸不匹配。',PRODUCT_DETAILS_REQUIRED:'请至少选择一张商品详情图。',INVALID_PRODUCT_PRICE:'商品价格须为非负金额，最多两位小数。',ACCESSORY_COMPATIBILITY_REQUIRED:'请为饰品至少配置一套适配造型。',INVALID_ACCESSORY_COMPATIBILITY:'饰品的角色与造型不匹配，请检查适配配置。',EXISTING_COMPATIBILITY_MUST_REMAIN:'已发布的适配关系不能直接移除，请保留用户已有使用权。',PUBLISHED_ITEM_CANNOT_BE_DELETED:'已上架的 IP 不能直接删除，请先下架后再删除。',IP_HAS_MAPPED_ENTITIES:'该 IP 仍有关联实体，不能删除。',BRAND_IP_LINKED_TO_SHOP_PRODUCTS:'该 IP 仍有绑定商品，请先在商品管理解除绑定后再删除。',PUBLISHED_IDENTITY_CANNOT_CHANGE:'已发布的角色编码、默认造型或装扮归属不能更换。',DUPLICATE_CHARACTER_CODE:'角色编码重复，请使用不同编码。',PUBLISH_CHARACTER_FIRST:'请先发布该角色，再关联实体。',ENTITY_CHARACTER_IMMUTABLE:'已有实体关联不能直接改绑。',EXISTING_IP_CODE_MISMATCH:'角色编码与实体已有 IP 编码不一致，请核实后再关联。',ADMIN_USERNAME_TAKEN:'此账号名称已被使用。',ADMIN_PASSWORD_INVALID:'密码至少 12 个字符，且 UTF-8 编码不超过 72 字节。',CURRENT_PASSWORD_INCORRECT:'当前密码不正确。',CANNOT_DISABLE_SELF_OR_OWNER:'不能停用自己或初始管理员。',INVALID_TASK_NAME:'请输入 1～80 字的任务名称。',CHARACTER_NOT_PUBLISHED:'所选品牌 IP 尚未发布，请先在「品牌 IP 管理」发布后再发码。',INVALID_COUNT:'单次发码数量须在 1～10000 之间。',INVALID_REMARK:'备注不能超过 500 字。',INVALID_IP_CODE:'IP 短码须为 2～8 位大写字母或数字（首位为字母），例如 GH。',INVALID_BATCH_NO:'批次号仅支持字母、数字、下划线和连字符，长度不超过 48 位。',BATCH_NO_EXISTS:'该批次号已存在，请更换批次号后重试。',TASK_NOT_FOUND:'未找到该发码任务。',INVALID_BIRD_CODE:'小鸟编码不合法或超过 32 位，请缩短 IP 短码后重试。',BIRD_NOT_FOUND:'未找到该编码对应的小鸟。',INVALID_SOUVENIR_NAME:'请填写 1～80 字的特产名称。',INVALID_SOUVENIR_TIER:'特产档位必须是正经特产或穷游小物件。',INVALID_SOUVENIR_CODE:'特产编码仅支持 2～64 位字母、数字、下划线或连字符。',DUPLICATE_SOUVENIR_CODE:'特产编码已存在，请更换。',SOUVENIR_NOT_FOUND:'该特产不存在或已被删除。'
}
const adminRoot = import.meta.env.VITE_APP_BASE_API
const birdResource = /^\/(brand-ips|content|entities|shop|activities|souvenirs|app-config)(?:[/?]|$)/

export function adminPath(path) {
 return adminRoot + (birdResource.test(path) ? '/bird' : '') + path
}

export async function api(path,options={}) {
 const headers={Authorization:'Bearer '+getToken(),...options.headers};
 if(options.body && !(options.body instanceof FormData)){headers['Content-Type']='application/json';options.body=JSON.stringify(options.body)}
 const {timeoutMs=20000,...request}=options;
 const response=await fetch(adminPath(path),{...request,headers,signal:AbortSignal.timeout(timeoutMs)});
 if(!response.ok){const e=await response.json().catch(()=>({message:''}));if((response.status===401||e.code==='ADMIN_LOGIN_REQUIRED')&&!redirectingToLogin){redirectingToLogin=true;removeToken();const base=(import.meta.env.BASE_URL||'/admin/').replace(/\/+$/,'');const current=location.pathname+location.search;const redirect=current.startsWith(base)?current.slice(base.length)||'/':'/';setTimeout(()=>{location.href=base+'/login?redirect='+encodeURIComponent(redirect)},60)}const shopValidation=['INVALID_SHOP_PRODUCT','INVALID_SHOP_QUERY'].includes(e.code)&&typeof e.message==='string'?e.message:null;const fallback=response.status===404?'接口未开放或网关路由未放行（HTTP 404），请确认后端与 Nginx 配置已同步更新。':response.status>=500?`服务端处理失败（HTTP ${response.status}），请稍后重试或查看后端日志。`:(typeof e.message==='string'&&e.message.trim()?e.message.trim():'操作未完成，请检查输入内容后重试。');const error=new Error((String(e.code||e.message).startsWith('IP_EXPRESSION_REQUIRED:')?'请补齐表情图片：'+String(e.code||e.message).split(':')[1]:null)||shopValidation||messages[e.code]||messages[e.message]||fallback);error.code=e.code;error.status=response.status;throw error}
 return response.status===204?null:response.json()
}
export const id=()=>crypto.randomUUID().replaceAll('-','');
export async function assetUrl(assetId){if(!assetId)return '';const r=await fetch(adminPath('/assets/'+encodeURIComponent(assetId)),{headers:{Authorization:'Bearer '+getToken()}});if(!r.ok)throw new Error('素材加载失败');return URL.createObjectURL(await r.blob())}

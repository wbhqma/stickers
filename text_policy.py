"""Shared policy for form fields and OCR. No adult-word list."""
import re
import unicodedata

# Run on the original words as well as a punctuation-free form. Avoid
# treating an ordinary reference to a platform as a request for contact.
LINK = re.compile(
    r"(?:https?|ftp|weixin|tg|mailto|tel|sms|whatsapp):|www\."
    r"|[a-z0-9\u4e00-\u9fff-]{1,63}\.(?:com|cn|net|org|top|xyz|cc|co|io|me|vip|shop|store|"
    r"site|link|live|app|club|fun|pro|info|biz|gg|tv|us|im|ink|online|cloud|"
    r"tech|ai|dev|ly|one|wang|work|win|icu|to|ru|uk|jp|hk|"
    r"tw|de|asia|bz|page|中国|公司|网络)(?![a-z])"
    r"|(?:\d{1,3}\.){3}\d{1,3}(?::\d+)?"
    r"|@[\w.-]+|[a-z0-9._+-](?:\[at\]|\(at\))[a-z0-9.-]+\."
)
CONTACT = re.compile(
    r"联系方式|聯繫方式|联系我|聯繫我|联系客服|私聊我|私信我|加好友|交友群|加我|"
    r"(?:加|搜|关注|添加|聯繫|联系|详询|咨询|私信|扫码)(?:我|本人|客服|我的)?"
    r"(?:微[信芯]|薇信|威信|微|薇|v信|vx|wx|v|qq|q群|群|好友|客服|公众号|电报|飞机)"
    r"|(?:微信|威信|薇信|微芯|微訊|wechat|weixin|扣扣|企鹅号|扣群|qq群|群号|"
    r"电报|飞机号|telegram|whatsapp|lineid|discord|skype|instagram|小红书号|wxid|"
    r"小红书id|微博号|快手号|b站uid|微信搜|qq邮箱|联系邮箱|粉丝群|交流群|"
    r"抖音号|公众号|支付宝|邮箱|邮箱地址|电话|手机|热线|客服|热线电话|联系)"
    r"(?:号码?|id|同号)?[a-z0-9]{3,}"
    r"|(?:vx|wx|v信|qq|加v|加q|tg|q群)(?:号码?|id)?[a-z0-9]{3,}"
    r"|(?:微信号|公众号搜|进群|入群|扫码|掃碼|扫二维码|扫描二维码|长按识别|"
    r"关注公众号|私信领取|私聊领取|加微|加薇|同微|同v|"
    r"contactme|contactus|dmme|joinmygroup|addmeon|callnow|textmeat)"
)
PROMOTION = re.compile(
    r"招商|招代理|招加盟|诚招|诚聘|招聘|高薪兼职|兼职日结|日赚|月入过万|"
    r"推广|商务合作|广告|廣告|接单|代练|出售|购买|下单|抢购|开售|咨询价格|"
    r"代购|代充|代刷|代发货|引流|带货|优惠券|领券|优惠码|折扣码|邀请码|"
    r"推荐码|返利|返现|拼团|团购|秒杀|特价|限时优惠|促销|清仓|全场.{0,5}折|"
    r"新店开业|开业大酬宾|买[一二三\d]送[一二三\d]|满\d+减\d+|"
    r"包邮|满减|到手价|尝鲜价|原价\d|现价\d|售价|批发价|"
    r"欢迎选购|热卖|直销|正品保障|全国发货|优惠价|低价出|新品上市|"
    r"进店|进直播间|点击链接|点击领取|免费领取|免费试用|点击下载|"
    r"立即下载|扫码下载|下载app|关注我|求关注|求转发|点个关注|"
    r"点击主页|主页有|看我主页|主页领|小黄车|点我头像|私信咨询|"
    r"buy(?:now|onegetone)|shopnow|ordernow|freeshipping|limitedoffer|forsale|"
    r"promocode|couponcode|discountcode|sponsoredby|clickhere|subscribe(?:now|to)|"
    r"followme|downloadnow|signuptoday|free(?:trial|giveaway)|\d+折(?:起|优惠|抢购)"
)
PRICE = re.compile(
    r"[¥$€£]\s*\d|\d\s*%\s*off|(?:仅需|只要|限时|直降|立减|满\d+减)\s*\d"
    r"|\d\.\d{1,2}\s*(?:元|块|rmb|usd)|\d\s*(?:元|块)(?:起|包邮|秒杀|抢购|一件|每件|/|即可)"
    r"|(?:电话|热线|手机|qq|微信|客服|vx|wx|tg|加v|加q|v|q)\s*[:：=]\s*[\w-]{3,}"
)
DIGITS = str.maketrans("零〇一幺二两三四五六七八九", "0011223456789")
SEPARATORS = re.compile(r"[\W_]+", re.UNICODE)


def blocked(text):
    text = unicodedata.normalize("NFKC", text).casefold()
    text = "".join(c for c in text if unicodedata.category(c) != "Cf")
    if PRICE.search(text):
        return True
    tight = re.sub(r"\s+", "", text).replace("。", ".")
    tight = re.sub(r"点(?=com|cn|net|org|xyz|top)|\[(?:dot|\.)\]|\(dot\)", ".", tight)
    if LINK.search(text) or LINK.search(tight):
        return True
    compact = SEPARATORS.sub("", tight)
    if CONTACT.search(compact) or PROMOTION.search(compact):
        return True
    # Mobile numbers, landlines and long numeric account IDs, including
    # Chinese numerals and numbers separated by spaces, dashes or emoji.
    numbers = compact.translate(DIGITS)
    return bool(re.search(r"\d{7}|(?:qq|扣扣|电话|群号|加q|加我|q群)\d{5,}", numbers))

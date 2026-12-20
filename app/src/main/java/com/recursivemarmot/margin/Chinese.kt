package com.recursivemarmot.margin

import okhttp3.HttpUrl.Companion.toHttpUrl

private val finance = listOf(
    Hit("阅读上市公司年报讲义","中国投资者网 · 公开讲义","https://www.investor.org.cn/xxzx/tjzl/tjnrgmjytx/bk/kj/jyxl_3795/202311/P020231123510126344234.pdf","PDF"),
    Hit("读懂上市公司财务报告","中国投资者网 · 公开讲义","https://www.investor.org.cn/xxzx/tjzl/tjnrgmjytx/bk/kj/jyxl_3795/202311/P020231123509019385315.pdf","PDF"),
    Hit("公募基金基础知识和基本分析方法","中国投资者网 · 公开讲义","https://www.investor.org.cn/xxzx/tjzl/tjnrgmjytx/bk/kj/202302/P020230221401278424937.pdf","PDF"),
    Hit("浅谈基金投资","中国投资者网 · 公开讲义","https://www.investor.org.cn/xxzx/tjzl/tjnrgmjytx/bk/kj/jyxl_3454/202303/P020230307522078357766.pdf","PDF"),
    Hit("新生态环境下的股票配置","中国投资者网 · 公开讲义","https://www.investor.org.cn/learning_center/gmjytx/bk/kj/202302/P020230301605564244174.pdf","PDF"),
    Hit("30岁之前的投资理财该怎么做？","中国投资者网 · 公开讲义","https://www.investor.org.cn/xxzx/tjzl/tjnrgmjytx/yjs/kj/jyxl_3472/202303/P020230307532622231916.pdf","PDF"),
    Hit("读懂上市公司报告之招股说明书","中国投资者网 · 公开讲义","https://www.investor.org.cn/learning_center/gmjytx/bk/kj/jyxl_3370/202302/P020230222354203895664.pdf","PDF"),
    Hit("投资者入市手册（股票篇）","深交所 · 投教手册","https://www.szse.cn/www/investor/institute/bookshelf/manualseriesbook/P020190322685818724112.pdf","PDF")
)
private val books = listOf(
    Hit("证券分析（全新升级版）上下册","豆瓣阅读 · 格雷厄姆、多德 · 分册试读","https://read.douban.com/bundle/655604542/"),
    Hit("聪明的投资者（第4版 注疏点评版）","得到 · 格雷厄姆 · 试读","https://www.dedao.cn/ebook/detail?id=gO8xJGVarB2qEQoplXvY14JRbVdnz0zZbN0jPmyDANKge8O65LG7Mk9xZYk69Zry"),
    Hit("穷查理宝典（全新增订本）","豆瓣阅读 · 芒格、考夫曼 · 平台阅读","https://read.douban.com/ebook/330997671/"),
    Hit("国富论","豆瓣阅读 · 亚当·斯密 · 平台阅读","https://read.douban.com/ebook/644838/")
)
fun chinese(raw:String):List<Hit> {
    val q=raw.trim().removeSurrounding("《","》")
    val exact=books.filter { q in it.title || q in it.info }
    val related=when {
        q.isEmpty() || q in listOf("商业","财经","投资","理财","金融","中文") -> finance
        exact.isNotEmpty() || q in listOf("价值投资","证券","巴菲特","估值") -> finance.filter { "上市" in it.title || "股票" in it.title }
        q in listOf("财报","财务","资产负债表","现金流","财务报表") -> finance.take(2)
        else -> finance.filter { q in it.title || q in it.info }
    }
    return exact + related.map {
        if (q.isEmpty() || q in it.title) it else it.copy(info="相关资料 · "+it.info)
    }
}

fun domesticLinks(q:String) = listOf(
    "豆瓣阅读" to "https://read.douban.com/search".toHttpUrl().newBuilder().addQueryParameter("q",q).build().toString(),
    "豆瓣图书" to "https://search.douban.com/book/subject_search".toHttpUrl().newBuilder().addQueryParameter("search_text",q).build().toString(),
    "微信读书" to "https://weread.qq.com/web/search".toHttpUrl().newBuilder().addQueryParameter("keyword",q).build().toString()
)

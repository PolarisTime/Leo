package com.leo.erp.market.web.dto;

import java.time.LocalDate;
import java.util.List;

/**
 * 手动同步行情请求。
 *
 * @param date       行情日期, 缺省由控制器按 {@code leo.timezone} 统一取当天
 * @param periods    需要同步的时段(上午/中午/下午); 空表示全部时段
 * @param source     数据源: MYSTEEL(默认)/STEELX
 * @param region     西本地区(城市中文名); 仅 source=STEELX 时使用, 空表示全部已配置地区
 * @param articleUrl 指定 Mysteel 文章链接(可选); 填写后直接抓取并导入该单篇文章, 仅 MYSTEEL 支持
 */
public record SteelQuoteSyncRequest(LocalDate date, List<String> periods,
                                    String source, String region, String articleUrl) {

    public SteelQuoteSyncRequest {
        periods = periods == null ? List.of() : List.copyOf(periods);
    }

    public SteelQuoteSyncRequest(LocalDate date, List<String> periods) {
        this(date, periods, null, null, null);
    }

    public SteelQuoteSyncRequest(LocalDate date, List<String> periods, String source, String region) {
        this(date, periods, source, region, null);
    }
}

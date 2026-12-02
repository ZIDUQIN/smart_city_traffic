package com.smartcity.traffic.voice.service;

import com.smartcity.traffic.dto.RemainResponse;
import com.smartcity.traffic.dto.StationVO;
import com.smartcity.traffic.dto.TrainSearchVO;
import com.smartcity.traffic.service.TicketService;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * 语音测试共用件：真实的 61 个站名 + 一张可控的通车表。
 *
 * <p>站名表来自 test resources 的 stations.tsv，不连库；
 * 通车表由各测试自己给，用来验证"文本像不够、业务成立才是硬证据"。</p>
 */
final class VoiceTestSupport {

    private VoiceTestSupport() {
    }

    static List<StationVO> stations() {
        List<StationVO> list = new ArrayList<>();
        try (BufferedReader br = new BufferedReader(new InputStreamReader(
                VoiceTestSupport.class.getClassLoader().getResourceAsStream("stations.tsv"),
                StandardCharsets.UTF_8))) {
            String line;
            while ((line = br.readLine()) != null) {
                String[] parts = line.split("\t");
                if (parts.length >= 2 && !parts[0].isBlank()) {
                    list.add(new StationVO(null, parts[0].trim(), parts[1].trim()));
                }
            }
        } catch (Exception e) {
            throw new IllegalStateException("读取站名测试数据失败", e);
        }
        if (list.isEmpty()) {
            throw new IllegalStateException("stations.tsv 是空的");
        }
        return list;
    }

    /** 只实现查票和车站列表；余票查询用不到 */
    static final class StubTicketService implements TicketService {

        private final List<StationVO> stations;

        private final Set<String> routes;

        StubTicketService(List<StationVO> stations, Set<String> routes) {
            this.stations = stations;
            this.routes = routes;
        }

        @Override
        public RemainResponse queryRemain(String trainNo, LocalDate travelDate,
                                          Integer fromSeq, Integer toSeq, String seatNo) {
            return null;
        }

        @Override
        public List<TrainSearchVO> search(String fromStation, String toStation, LocalDate travelDate) {
            if (routes.contains(fromStation + "→" + toStation)) {
                return List.of(new TrainSearchVO());
            }
            return List.of();
        }

        @Override
        public List<StationVO> stations() {
            return stations;
        }

        @Override
        public boolean routeExists(String fromStation, String toStation) {
            return routes.contains(fromStation + "→" + toStation);
        }
    }
}

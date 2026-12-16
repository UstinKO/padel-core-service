package com.padle.core.web.conduct.kingofcourt;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TeamDTO {
    private Integer teamNumber;
    private List<PlayerInfoDTO> players;
}

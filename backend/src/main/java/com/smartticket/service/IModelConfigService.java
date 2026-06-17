package com.smartticket.service;

import com.baomidou.mybatisplus.extension.service.IService;
import com.smartticket.dto.ModelConfigDTO;
import com.smartticket.entity.ModelConfig;
import com.smartticket.vo.ModelDetailVO;
import com.smartticket.vo.ModelVO;

import java.util.List;

public interface IModelConfigService extends IService<ModelConfig> {
    void addNewModel(ModelConfigDTO modelConfigDTO);

    void updateModel(ModelConfigDTO modelConfigDTO);

    List<ModelVO> getModelList();

    ModelDetailVO getDetailById(Integer id);

    void enableOrNot(String modelId, Integer status);

    ModelVO getDefaultModel();

    void deleteModel(String modelId);
}

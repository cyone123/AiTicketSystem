package com.smartticket.service.impl;

import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.smartticket.dto.ModelConfigDTO;
import com.smartticket.entity.ModelConfig;
import com.smartticket.factory.AiModelFactory;
import com.smartticket.factory.AiServiceFactory;
import com.smartticket.mapper.ModelConfigMapper;
import com.smartticket.properties.DefaultModelProperties;
import com.smartticket.service.IModelConfigService;
import com.smartticket.vo.ModelDetailVO;
import com.smartticket.vo.ModelVO;
import jakarta.annotation.Resource;
import org.springframework.beans.BeanUtils;
import org.springframework.stereotype.Service;

import java.awt.image.WritableRaster;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Service
public class ModelConfigServiceImpl extends ServiceImpl<ModelConfigMapper, ModelConfig> implements IModelConfigService{

    @Resource
    private DefaultModelProperties defaultModelProperties;
    @Resource
    private AiModelFactory aiModelFactory;
    @Resource
    private AiServiceFactory aiServiceFactory;
    @Resource
    private ModelConfigMapper modelConfigMapper;

    @Override
    public void addNewModel(ModelConfigDTO modelConfigDTO) {
        ModelConfig modelConfig = new ModelConfig();
        BeanUtils.copyProperties(modelConfigDTO, modelConfig);
        modelConfig.setCreateTime(LocalDateTime.now());

        aiModelFactory.addModel(modelConfig);
        this.save(modelConfig);
    }

    @Override
    public void updateModel(ModelConfigDTO modelConfigDTO) {
        Integer id = modelConfigDTO.getId();
        ModelConfig oldModelConfig = this.query().eq("id", id).one();
        ModelConfig newModelConfig = new ModelConfig();
        BeanUtils.copyProperties(modelConfigDTO, newModelConfig);

        if (modelConfigDTO.getStatus() != 0) {
            aiModelFactory.removeModel(oldModelConfig.getModelId());
            aiModelFactory.addModel(newModelConfig);
            aiServiceFactory.removeAiService(oldModelConfig.getModelId());
        }
        modelConfigMapper.updateByModelConfig(newModelConfig);
    }

    @Override
    public List<ModelVO> getModelList() {
        List<ModelVO> modelVOS = new ArrayList<>();
        List<ModelConfig> modelConfigList = this.query().list();

        for (ModelConfig modelConfig : modelConfigList) {
            ModelVO modelVO = new ModelVO();
            BeanUtils.copyProperties(modelConfig, modelVO);
            modelVOS.add(modelVO);
        }
        return modelVOS;
    }

    @Override
    public ModelDetailVO getDetailById(Integer id) {
        ModelConfig modelConfig = this.query().eq("id", id).one();
        ModelDetailVO modelDetailVO = new ModelDetailVO();
        BeanUtils.copyProperties(modelConfig, modelDetailVO);
        return modelDetailVO;
    }

    @Override
    public void enableOrNot(String modelId, Integer status) {
        ModelConfig modelConfig = this.query().eq("model_id", modelId).one();
        if (modelConfig == null) {
            throw new IllegalArgumentException("没有该模型：" + modelId);
        }
        this.update(new UpdateWrapper<ModelConfig>().eq("model_id", modelId).set("status", status));
        if (status == 0) {
            aiModelFactory.removeModel(modelId);
            aiServiceFactory.removeAiService(modelId);
        }else if (status == 1) {
            aiModelFactory.addModel(modelConfig);
        }
    }

    @Override
    public ModelVO getDefaultModel() {
        return ModelVO.builder()
                .modelId("default")
                .modelName(defaultModelProperties.getModelName())
                .status(1)
                .type("openai")
                .build();
    }

    @Override
    public void deleteModel(String modelId) {
        ModelConfig model = this.query().eq("model_id", modelId).one();
        if (model == null) {
            throw new IllegalArgumentException("model不存在:" + modelId);
        }
        if (model.getStatus() == 1) {
            aiModelFactory.removeModel(modelId);
            aiServiceFactory.removeAiService(modelId);

        }
        modelConfigMapper.delete(Wrappers.query(ModelConfig.class).eq("model_id", modelId));
    }
}

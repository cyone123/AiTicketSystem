package com.smartticket.service.impl;

import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.smartticket.dto.ModelConfigDTO;
import com.smartticket.entity.ModelConfig;
import com.smartticket.factory.AiModelFactory;
import com.smartticket.mapper.ModelConfigMapper;
import com.smartticket.properties.DefaultModelProperties;
import com.smartticket.properties.BenchmarkMockProperties;
import com.smartticket.service.IModelConfigService;
import com.smartticket.vo.ModelDetailVO;
import com.smartticket.vo.ModelVO;
import jakarta.annotation.Resource;
import org.springframework.beans.BeanUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

@Service
public class ModelConfigServiceImpl extends ServiceImpl<ModelConfigMapper, ModelConfig> implements IModelConfigService {

    @Resource
    private DefaultModelProperties defaultModelProperties;
    @Resource
    private AiModelFactory aiModelFactory;
    @Resource
    private BenchmarkMockProperties benchmarkMockProperties;
    @Resource
    private ModelConfigMapper modelConfigMapper;

    /**
     * 新增模型：先落库，再热加载到内存工厂。
     * 先库后缓存可保证缓存中不会出现库里不存在的模型；
     * addModel 校验/构建失败会抛异常回滚整个事务，缓存与库保持一致。
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void addNewModel(ModelConfigDTO modelConfigDTO) {
        ModelConfig modelConfig = new ModelConfig();
        BeanUtils.copyProperties(modelConfigDTO, modelConfig);
        modelConfig.setCreateTime(LocalDateTime.now());

        this.save(modelConfig);
        if (Objects.equals(modelConfig.getStatus(), 1)) {
            aiModelFactory.addModel(modelConfig);
        }
    }

    /**
     * 修改模型：先更新库，再同步内存。
     * 卸载旧实例后，从库里读取合并后的完整配置重建，避免 DTO 缺字段导致构建出错。
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void updateModel(ModelConfigDTO modelConfigDTO) {
        Integer id = modelConfigDTO.getId();
        ModelConfig oldModelConfig = this.getById(id);
        if (oldModelConfig == null) {
            throw new IllegalArgumentException("model不存在: id=" + id);
        }
        ModelConfig newModelConfig = new ModelConfig();
        BeanUtils.copyProperties(modelConfigDTO, newModelConfig);

        modelConfigMapper.updateByModelConfig(newModelConfig);

        // 同步内存：先卸载旧实例（modelId 可能变化），再按新状态决定是否加载
        aiModelFactory.removeModel(oldModelConfig.getModelId());
        ModelConfig merged = this.getById(id);
        if (Objects.equals(merged.getStatus(), 1)) {
            aiModelFactory.addModel(merged);
        }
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
        ModelConfig modelConfig = this.getById(id);
        ModelDetailVO modelDetailVO = new ModelDetailVO();
        BeanUtils.copyProperties(modelConfig, modelDetailVO);
        return modelDetailVO;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void enableOrNot(String modelId, Integer status) {
        ModelConfig modelConfig = this.query().eq("model_id", modelId).one();
        if (modelConfig == null) {
            throw new IllegalArgumentException("没有该模型：" + modelId);
        }
        this.update(new UpdateWrapper<ModelConfig>().eq("model_id", modelId).set("status", status));
        if (Objects.equals(status, 0)) {
            aiModelFactory.removeModel(modelId);
        } else if (Objects.equals(status, 1)) {
            aiModelFactory.addModel(modelConfig);
        }
    }

    @Override
    public ModelVO getDefaultModel() {
        boolean benchmarkMock = benchmarkMockProperties.isEnabled();
        return ModelVO.builder()
                .modelId("default")
                .modelName(benchmarkMock ? "benchmark-mock" : defaultModelProperties.getModelName())
                .status(1)
                .type(benchmarkMock ? "mock" : "openai")
                .build();
    }

    /**
     * 删除模型：先删库，再卸载内存实例。
     * 先库后缓存避免库删除失败却已从内存移除导致的不一致。
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void deleteModel(String modelId) {
        ModelConfig model = this.query().eq("model_id", modelId).one();
        if (model == null) {
            throw new IllegalArgumentException("model不存在:" + modelId);
        }
        modelConfigMapper.delete(Wrappers.query(ModelConfig.class).eq("model_id", modelId));
        aiModelFactory.removeModel(modelId);
    }
}

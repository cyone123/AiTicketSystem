package com.smartticket.controller;

import com.smartticket.dto.ModelConfigDTO;
import com.smartticket.result.Result;
import com.smartticket.service.impl.ModelConfigServiceImpl;
import com.smartticket.vo.ModelDetailVO;
import com.smartticket.vo.ModelVO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.Resource;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.service.annotation.DeleteExchange;

import java.util.List;

@RestController
@Tag(name = "模型配置相关接口")
@RequestMapping("/modelConfig")
public class ModelConfigController {

    @Resource
    private ModelConfigServiceImpl modelConfigService;

    @Operation(summary = "获取默认模型信息")
    @GetMapping("/default")
    public Result<ModelVO> getDefaultModel(){
        ModelVO ModelVO = modelConfigService.getDefaultModel();
        return Result.success(ModelVO);
    }

    @Operation(summary = "获取模型列表")
    @GetMapping("")
    public Result<List<ModelVO>> getModelList(){
        List<ModelVO> modelVO = modelConfigService.getModelList();
        return Result.success(modelVO);
    }

    @Operation(summary = "获取某个模型详情")
    @GetMapping("/detail/{id}")
    public Result<ModelDetailVO> getDetailById(@PathVariable Integer id){
        ModelDetailVO modelDetailVO = modelConfigService.getDetailById(id);
        return Result.success(modelDetailVO);
    }

    @Operation(summary = "新增模型")
    @PostMapping("")
    public Result addModel(@RequestBody ModelConfigDTO modelConfigDTO){
        modelConfigService.addNewModel(modelConfigDTO);
        return Result.success();
    }

    @Operation(summary = "修改某个模型")
    @PutMapping("")
    public Result updateModel(@RequestBody ModelConfigDTO modelConfigDTO){
        modelConfigService.updateModel(modelConfigDTO);
        return Result.success();
    }

    @Operation(summary = "启用禁用模型")
    @PutMapping("/startOrNot")
    public Result enableOrNot(@RequestParam String modelId, @RequestParam Integer status){
        modelConfigService.enableOrNot(modelId, status);
        return Result.success();
    }

    @Operation(summary = "删除某个模型")
    @DeleteMapping("")
    public Result deleteModel(@RequestParam String modelId){
        modelConfigService.deleteModel(modelId);
        return Result.success();
    }

}

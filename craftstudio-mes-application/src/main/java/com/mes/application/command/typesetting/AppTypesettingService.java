package com.mes.application.command.typesetting;

import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONObject;
import com.mes.application.command.api.AlgorithmCoreApiService;
import com.mes.application.command.graphics.GraphicsWorkflowService;
import com.mes.domain.shared.graphics.GraphicsWorkflow;
import com.mes.application.command.graphics.RemoteGraphics;
import com.mes.application.command.graphics.SvgResourceReader;
import com.mes.application.command.api.ProductCoreApiService;
import com.mes.application.command.api.resp.MaterialDevelopedSizeResponse;
import com.mes.application.command.api.req.FormeGenerationRequest;
import com.mes.application.command.api.req.NestingRequest;
import com.mes.application.command.api.req.NormalizedFormeGenerationRequest;
import com.mes.application.command.printingPlate.AppPrintingPlateService;
import com.mes.application.command.printingPlate.PrintTaskFactory;
import com.mes.application.command.api.vo.CallbackConfig;
import com.mes.application.command.api.resp.NestingResponse;
import com.mes.application.command.api.resp.FormeGenerationResponse;
import com.mes.application.command.api.vo.CallbackCustomValue;
import com.mes.application.command.api.vo.UploadConfig;
import com.mes.application.command.orderPreprocessing.splice.SpliceProcessStrategies;
import com.aliyun.oss.OSS;
import com.aliyun.oss.OSSClientBuilder;
import com.aliyun.oss.model.ObjectMetadata;
import com.mes.application.command.typesetting.layout.FormeBuildContext;
import com.mes.application.command.typesetting.layout.CaifuOpenBackA30HFilmNestingRuleService;
import com.mes.application.command.typesetting.layout.FormeLayoutBuildResult;
import com.mes.application.command.typesetting.layout.NestingRequestRuleService;
import com.mes.application.command.typesetting.layout.NormalizedFormeLayoutBuildService;
import com.mes.application.command.typesetting.layout.NormalizedFormeProperties;
import com.mes.application.command.typesetting.nesting.NestingRequestComposeService;
import com.mes.application.command.typesetting.service.CompbusSvgPaddingService;
import com.mes.application.command.typesetting.service.MarkedNestingElementService;
import com.mes.application.command.typesetting.layout.TypesettingLayoutModeBuildService;
import com.mes.application.command.typesetting.layout.TypesettingLayoutModeConfirmService;
import com.mes.application.command.typesetting.strategy.MirrorFormeStrategy;
import com.mes.application.command.typesetting.strategy.NestingManifestStrategy;
import com.mes.application.command.typesetting.strategy.SpecialCraftMarkStrategy;
import com.mes.application.command.typesetting.support.CaifuSeparatorMarkers;
import com.mes.application.command.typesetting.support.OssTagUploadService;
import com.mes.application.command.typesetting.enums.FormeGenerationElementType;
import com.mes.application.command.typesetting.enums.MachiningCompType;
import com.mes.application.command.typesetting.enums.TypesettingSourceType;
import com.mes.application.command.typesetting.vo.*;
import com.mes.application.dto.req.typesetting.GenerateQrCodeRequest;
import com.mes.application.dto.req.typesetting.GenerateTempCodeRequest;
import com.mes.application.dto.TypesettingQuery;
import com.mes.application.dto.req.typesetting.ConfirmPrintRequest;
import com.mes.application.dto.req.typesetting.BatchConfirmLayoutRequest;
import com.mes.application.dto.req.typesetting.BatchConfirmPrintRequest;
import com.mes.application.dto.req.typesetting.GangedFormeInput;
import com.mes.application.dto.req.typesetting.LayoutConfirmRequest;
import com.mes.application.dto.req.typesetting.RetryConfirmedFormeRequest;
import com.mes.domain.base.repository.ApiResponse;
import com.mes.domain.shared.utils.JsonLogUtil;
import com.mes.domain.manufacturer.manufacturerMeta.entity.ManufacturerDeviceCfg;
import com.mes.domain.manufacturer.manufacturerMeta.repository.ManufacturerDeviceCfgRepository;
import com.mes.domain.manufacturer.procedureFlow.entity.ProcedureFlow;
import com.mes.domain.manufacturer.procedureFlow.entity.ProcedureFlowNode;
import com.mes.domain.manufacturer.procedureFlow.util.ProcedureFlowNodeMatcher;
import com.mes.domain.manufacturer.procedureFlow.enums.NodeStatus;
import com.mes.domain.manufacturer.productionPiece.entity.MirrorConfig;
import com.mes.domain.manufacturer.productionPiece.entity.ProductionPiece;
import com.mes.domain.manufacturer.productionPiece.entity.PieceQuantityTransfer;
import com.mes.domain.manufacturer.productionPiece.service.ProductionPieceService;
import com.mes.domain.manufacturer.typesetting.entity.TypesettingContainerWidthInset;
import com.mes.domain.manufacturer.typesetting.entity.TypesettingInfo;
import com.mes.domain.manufacturer.typesetting.vo.TypesettingDownloadTaskData;
import com.mes.domain.manufacturer.typesetting.vo.TypesettingSourceCell;
import com.mes.domain.manufacturer.typesetting.entity.TypesettingPrintTask;
import com.mes.domain.manufacturer.typesetting.enums.TypesettingLayoutMode;
import com.mes.domain.manufacturer.typesetting.enums.TypesettingStatus;
import com.mes.domain.manufacturer.typesetting.enums.TypesettingSequenceUsageType;
import com.mes.domain.manufacturer.typesetting.enums.LayoutSpecUseType;
import com.mes.domain.manufacturer.typesetting.service.LayoutSpecService;
import com.mes.domain.manufacturer.typesetting.service.TypesettingContainerWidthInsetService;
import com.mes.domain.manufacturer.typesetting.service.TypesettingPrintTaskService;
import com.mes.domain.manufacturer.typesetting.service.TypesettingService;
import com.mes.domain.manufacturer.typesetting.service.TypesettingSequencePoolService;
import com.mes.domain.manufacturer.typesetting.vo.TypesettingElement;
import com.mes.domain.manufacturer.printingPlate.enums.PrintingPlateStatus;
import com.mes.domain.manufacturer.printingPlate.vo.PrintSource;
import com.mes.domain.delivery.packagingBox.service.PackagingBoxService;
import com.mes.domain.manufacturer.typesettingResult.entity.TypesettingResult;
import com.mes.domain.manufacturer.typesettingResult.enums.TypesettingResultStatus;
import com.mes.domain.manufacturer.typesettingResult.service.BoardPacking;
import com.mes.domain.manufacturer.typesettingResult.service.TypesettingResultService;
import com.mes.domain.manufacturer.typesettingResult.vo.GangedFormeSection;
import com.mes.domain.manufacturer.typesettingResult.vo.NormalizedLabel;
import com.mes.domain.manufacturer.typesettingResult.vo.TypesettingResultInfo;
import com.mes.domain.order.orderInfo.entity.OrderItem;
import com.mes.domain.order.orderInfo.service.OrderItemService;
import com.mes.domain.order.orderInfo.service.OrderInfoService;
import com.mes.domain.order.orderInfo.entity.OrderInfo;
import com.mes.domain.order.productionPieceGenerationTask.entity.ProductionPieceGenerationTask;
import com.mes.domain.order.productionPieceGenerationTask.service.ProductionPieceGenerationTaskService;
import com.piliofpala.craftstudio.shared.application.product.mtoproduct.dto.MTOProductSpecDTO;
import com.piliofpala.craftstudio.shared.domain.base.exception.BusinessNotAllowException;
import com.piliofpala.craftstudio.shared.domain.base.repository.PagedResult;
import com.piliofpala.craftstudio.shared.domain.product.mtoproduct.vo.MaterialConfig;
import com.google.zxing.BarcodeFormat;
import com.google.zxing.client.j2se.MatrixToImageWriter;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import com.piliofpala.craftstudio.shared.infra.cloud.platforms.alicloud.AliCloudAuthService;
import com.piliofpala.craftstudio.shared.infra.cloud.storage.dto.ObjectStorageTempAuthConfig;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.apache.rocketmq.client.producer.SendResult;
import org.apache.rocketmq.client.producer.SendStatus;
import org.apache.rocketmq.spring.core.RocketMQTemplate;
import org.apache.rocketmq.spring.support.RocketMQHeaders;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.beans.BeanUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.connection.ReturnType;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.CollectionUtils;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.util.UriComponentsBuilder;

import jakarta.annotation.PostConstruct;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;
import java.io.ByteArrayOutputStream;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.net.URI;
import java.util.Base64;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.concurrent.TimeUnit;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.Comparator;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.Supplier;

import static com.mes.domain.manufacturer.typesettingResult.entity.TypesettingResult.FULL_BOARD;
import static com.mes.domain.manufacturer.typesettingResult.entity.TypesettingResult.NORMALIZED_BOARD_HEIGHTS_MM;
import static com.mes.domain.manufacturer.typesettingResult.entity.TypesettingResult.REMAINDER_BOARD;

@Slf4j
@Service
public class AppTypesettingService {

    private static final int SCOPED_FULL_LIST_SIZE = 999;

    private static final String LAYOUT_CONFIRM_CACHE_PREFIX = "layout:confirm:";
    private static final String TYPESETTING_OPERATION_LOCK_PREFIX = "typesetting:operation:lock:";
    private static final String PRINT_TASK_TOPIC = "typesetting_print_task";
    private static final String FORME_CALLBACK_LOCK_PREFIX = "typesetting:forme:callback:lock:";
    private static final List<TypesettingStatus> FORME_RETRY_STATUSES = List.of(
            TypesettingStatus.CONFIRM_IN_PROGRESS, TypesettingStatus.DISPATCH_IN_PROGRESS, TypesettingStatus.CONFIRMED);
    private static final long TYPESETTING_OPERATION_LOCK_EXPIRE_MINUTES = 10;
    private static final long CACHE_EXPIRE_HOURS = 72;
    private static final long NESTING_RELEASE_TIMEOUT_MINUTES = 5;
    private static final long NESTING_CALLBACK_RECORD_WAIT_MILLIS = 10_000;
    private static final long NESTING_CALLBACK_RECORD_POLL_MILLIS = 100;
    private static final DateTimeFormatter TYPESETTING_ID_TIME_FORMATTER = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");
    private static final String TEMP_CODE_QUEUE_KEY_PREFIX = "typesetting:temp-code:queue:";
    private static final String TEMP_CODE_QUEUE_INIT_KEY_PREFIX = "typesetting:temp-code:init:";
    private static final int TEMP_CODE_QUEUE_MAX = 100000;
    private static final Pattern SVG_LENGTH_PATTERN = Pattern.compile(
            "\\s*([0-9]+(?:\\.[0-9]+)?)\\s*(?:px|mm)?\\s*", Pattern.CASE_INSENSITIVE);
    private static final String MARKED_NESTING_PREFIX = "marked-nesting-";
    private static final int TAG_STRIP_HEIGHT_MM = 20;
    private static final String RESULT_LAYOUT_ID_PREFIX = "LAYOUT-RESULT-";
    public static final String NORMALIZED_LAYOUT_CALLBACK_PATH = "/api/manufacturerSide/test/callback/normalized_layout";
    public static final String NORMALIZED_FORME_CALLBACK_PATH = "/api/manufacturerSide/test/callback/normalized_forme";
    private static final String FORME_CALLBACK_PATH = "/api/manufacturerSide/typesetting/callback/generate_forme";
    private static final String NORMALIZED_FORME_OPERATION = "FORME_OP:NORMALIZED";
    private static final String NESTING_CALLBACK_PATH = "/api/manufacturerSide/typesetting/callback/generate_nested_files";
    private static final int DEFAULT_CONTAINER_WIDTH_INSET_COVER_BOARD_PARTS_MM = 16;
    private static final int DEFAULT_CONTAINER_HEIGHT_INSET_COVER_BOARD_PARTS_MM = 40;
    private static final int DEFAULT_CONTAINER_WIDTH_INSET_STANDARD_MM = 28;
    private static final TypesettingLayoutSpecVO DEFAULT_DEVELOPED_SIZE_LAYOUT_SPEC =
            new TypesettingLayoutSpecVO("1200*50000", 1200, 50000);
    /**
     * layoutMode -> builder 的运行时映射表。
     * 在容器初始化完成后由 initLayoutModeBuilders 填充。
     */
    private final Map<TypesettingLayoutMode, TypesettingLayoutModeBuildService> layoutModeBuildServiceMap = new EnumMap<>(TypesettingLayoutMode.class);
    private final Map<TypesettingLayoutMode, TypesettingLayoutModeConfirmService> layoutModeConfirmServiceMap = new EnumMap<>(TypesettingLayoutMode.class);
    private final Map<TypesettingLayoutMode, NestingRequestRuleService> nestingRequestRuleServiceMap = new EnumMap<>(TypesettingLayoutMode.class);
    private final Map<TypesettingLayoutMode, NestingRequestComposeService> nestingRequestComposeServiceMap = new EnumMap<>(TypesettingLayoutMode.class);
    @Autowired
    private TypesettingService domainTypesettingService;
    @Autowired
    private TypesettingResultService typesettingResultService;
    @Autowired
    private PackagingBoxService packagingBoxService;
    @Autowired
    private AppPrintingPlateService appPrintingPlateService;
    @Autowired
    private GraphicsWorkflowService graphicsWorkflowService;
    @Autowired
    private NormalizedFormeLayoutBuildService normalizedFormeLayoutBuildService;
    @Autowired
    private NormalizedFormeProperties normalizedFormeProperties;
    @Autowired
    private TypesettingContainerWidthInsetService containerWidthInsetService;
    @Autowired
    private LayoutSpecService layoutSpecService;
    @Autowired
    private ProductionPieceService productionPieceService;
    @Autowired
    private LayoutPieceSnapshots layoutPieceSnapshots;
    @Autowired
    private TypesettingPrintTaskService typesettingPrintTaskService;
    @Autowired
    private PrintTaskFactory printTaskFactory;
    @Autowired
    private TypesettingSequencePoolService typesettingSequencePoolService;
    @Autowired
    private OrderItemService orderItemService;
    @Autowired
    private OrderInfoService orderInfoService;
    @Autowired
    private ProductionPieceGenerationTaskService productionPieceGenerationTaskService;
    @Autowired
    private ManufacturerDeviceCfgRepository manufacturerDeviceCfgRepository;
    @Autowired
    private AlgorithmCoreApiService algorithmCoreApiService;
    @Autowired
    private RedisTemplate<String, Object> redisTemplate;
    @Autowired(required = false)
    private RocketMQTemplate rocketMQTemplate;
    @Autowired
    private AliCloudAuthService aliCloudAuthService;
    @Autowired
    private NestingManifestStrategy nestingManifestStrategy;
    @Autowired(required = false)
    private List<MirrorFormeStrategy> mirrorFormeStrategies;
    @Autowired(required = false)
    private List<SpecialCraftMarkStrategy> specialCraftMarkStrategies;
    @Autowired
    private RestTemplate restTemplate;
    @Autowired
    private ProductCoreApiService productCoreApiService;
    @Autowired
    private List<TypesettingLayoutModeBuildService> layoutModeBuildServices;
    @Autowired
    private OssTagUploadService ossTagUploadService;
    @Autowired
    private MarkedNestingElementService markedNestingElementService;
    @Autowired
    private CompbusSvgPaddingService compbusSvgPaddingService;
    @Autowired(required = false)
    private List<TypesettingLayoutModeConfirmService> layoutModeConfirmServices;
    @Autowired(required = false)
    private List<NestingRequestRuleService> nestingRequestRuleServices;
    @Autowired(required = false)
    private List<NestingRequestComposeService> nestingRequestComposeServices;
    @Value("${typesetting.sublimation-layout-validation-enabled:false}")
    private boolean sublimationLayoutValidationEnabled;

    @Value("${external.callbackApi.generate_nested_files:}")
    private String generateNestedFilesCallbackUrl;
    @Value("${external.callbackApi.generate_normalized_nested_files:}")
    private String generateNormalizedNestedFilesCallbackUrl;
    @Value("${external.callbackApi.generate_grid_nested_files:}")
    private String generateGridNestedFilesCallbackUrl;
    @Value("${external.callbackApi.generate_forme:}")
    private String generateFormeUrl;
    @Value("${external.callbackApi.generate_normalized_forme:}")
    private String generateNormalizedFormeCallbackUrl;
    @Value("${ali-cloud.oss.endpoint:${spring.cloud.alicloud.oss.endpoint:}}")
    private String ossEndpoint;
    @Value("${ali-cloud.oss.raw-bucket:${spring.cloud.alicloud.oss.bucket-name:}}")
    private String ossBucket;

    private static BigDecimal ceilBigDecimal(BigDecimal value) {
        if (value == null) {
            return null;
        }
        return value.setScale(0, RoundingMode.CEILING);
    }

    @PostConstruct
    public void initLayoutModeBuilders() {
        // 将所有模式构建器注册到 map，供 confirmLayout 阶段按 mode 分发调用
        if (layoutModeBuildServices == null) {
            return;
        }
        for (TypesettingLayoutModeBuildService buildService : layoutModeBuildServices) {
            layoutModeBuildServiceMap.put(buildService.supportMode(), buildService);
        }
        if (nestingRequestRuleServices != null) {
            for (NestingRequestRuleService ruleService : nestingRequestRuleServices) {
                nestingRequestRuleServiceMap.put(ruleService.supportMode(), ruleService);
                if (ruleService instanceof CaifuOpenBackA30HFilmNestingRuleService) {
                    nestingRequestRuleServiceMap.put(TypesettingLayoutMode.XY_CUTTING_AUX_LINE_CAIFU_OPEN_BACK_A30H_NO_FILM, ruleService);
                    nestingRequestRuleServiceMap.put(TypesettingLayoutMode.XY_CUTTING_AUX_LINE_CAIFU_OPEN_BACK_A30PRO_NO_FILM, ruleService);
                }
            }
        }
        if (nestingRequestComposeServices != null) {
            for (NestingRequestComposeService composeService : nestingRequestComposeServices) {
                nestingRequestComposeServiceMap.put(composeService.supportMode(), composeService);
            }
        }
        if (layoutModeConfirmServices == null) {
            return;
        }
        for (TypesettingLayoutModeConfirmService confirmService : layoutModeConfirmServices) {
            layoutModeConfirmServiceMap.put(confirmService.supportMode(), confirmService);
        }
    }

    /**
     * 统一查询接口
     * @param query 查询参数
     * @return 分页结果
     */
    public TypesettingPiecesQueryResult findTypesettingAndProductionPieces(TypesettingQuery query) {
        if (query == null) {
            throw new IllegalArgumentException("查询参数不能为空");
        }
        if (StringUtils.isBlank(query.getManufacturerMetaId())) {
            throw new IllegalArgumentException("manufacturerMetaId 不能为空");
        }

        int current = query.getCurrent() == null || query.getCurrent() < 1 ? 1 : query.getCurrent();
        int size = query.getSize() == null || query.getSize() < 1 ? 50 : Math.min(query.getSize(), 100);

        List<TypesettingProductionPieceVO> pageItems = new ArrayList<>(size);
        long globalOffset = (long) (current - 1) * size;
        boolean filterByOrderNames = hasOrderNameFilter(query);
        List<String> orderItemIds = filterByOrderNames ? resolveOrderNameItemIds(query) : null;
        boolean queryPartOnly = TypesettingSourceType.PART.getCode().equals(query.getSourceType());
        boolean queryTypesettingOnly = TypesettingSourceType.TYPESETTING.getCode().equals(query.getSourceType());
        boolean queryProductionPiecesByRoute = StringUtils.isNotBlank(query.getRouteId());
        boolean includeParts = !queryTypesettingOnly;
        boolean includeTypesettings = !queryPartOnly && !queryProductionPiecesByRoute && !filterByOrderNames;

        if (filterByOrderNames && (queryTypesettingOnly || orderItemIds.isEmpty())) {
            return new TypesettingPiecesQueryResult(new PagedResult<>(pageItems, 0L, size, current), pageItems);
        }
        if (queryTypesettingOnly) {
            long total = countPendingTypesettingInfos(query, null);
            pageItems.addAll(findPendingTypesettingItems(query, null, globalOffset, size));
            return new TypesettingPiecesQueryResult(new PagedResult<>(pageItems, total, size, current), pageItems);
        }

        long urgentPartTotal = includeParts ? countPendingTypesettingProductionPieces(query, true, orderItemIds) : 0;
        long urgentTypesettingTotal = includeTypesettings ? countPendingTypesettingInfos(query, true) : 0;
        long normalPartTotal = includeParts ? countPendingTypesettingProductionPieces(query, false, orderItemIds) : 0;
        long normalTypesettingTotal = includeTypesettings ? countPendingTypesettingInfos(query, false) : 0;

        // 全局顺序：加急优先；同一加急级别内零件优先于印版；各分组内部按创建时间正序。
        long[] skipped = {globalOffset};
        int remaining = size;
        remaining = appendPageBucket(pageItems, skipped, remaining, urgentPartTotal,
                (offset, limit) -> findPendingProductionPieceItems(query, true, offset, limit, orderItemIds));
        remaining = appendPageBucket(pageItems, skipped, remaining, urgentTypesettingTotal,
                (offset, limit) -> findPendingTypesettingItems(query, true, offset, limit));
        remaining = appendPageBucket(pageItems, skipped, remaining, normalPartTotal,
                (offset, limit) -> findPendingProductionPieceItems(query, false, offset, limit, orderItemIds));
        appendPageBucket(pageItems, skipped, remaining, normalTypesettingTotal,
                (offset, limit) -> findPendingTypesettingItems(query, false, offset, limit));

        long total = urgentPartTotal + urgentTypesettingTotal + normalPartTotal + normalTypesettingTotal;
        return new TypesettingPiecesQueryResult(new PagedResult<>(pageItems, total, size, current), pageItems);
    }

    /**
     * 查询符合待排版列表条件的全部数据，供筛选项接口汇总材料和工艺使用。
     *
     * <p>该查询不受列表页码和每页条数影响。数据按固定批次读取，避免为了生成筛选项
     * 再次把分页参数放大为一个不受控的值。</p>
     */
    public List<TypesettingProductionPieceVO> findAllTypesettingAndProductionPieces(TypesettingQuery query) {
        if (query == null) {
            throw new IllegalArgumentException("查询参数不能为空");
        }
        if (StringUtils.isBlank(query.getManufacturerMetaId())) {
            throw new IllegalArgumentException("manufacturerMetaId 不能为空");
        }

        List<TypesettingProductionPieceVO> items = new ArrayList<>();
        boolean filterByOrderNames = hasOrderNameFilter(query);
        List<String> orderItemIds = filterByOrderNames ? resolveOrderNameItemIds(query) : null;
        boolean queryPartOnly = TypesettingSourceType.PART.getCode().equals(query.getSourceType());
        boolean queryTypesettingOnly = TypesettingSourceType.TYPESETTING.getCode().equals(query.getSourceType());
        boolean queryProductionPiecesByRoute = StringUtils.isNotBlank(query.getRouteId());

        if (filterByOrderNames && (queryTypesettingOnly || orderItemIds.isEmpty())) {
            return items;
        }
        if (!queryTypesettingOnly) {
            appendAllItems(items, countPendingTypesettingProductionPieces(query, true, orderItemIds),
                    (offset, limit) -> findPendingProductionPieceItems(query, true, offset, limit, orderItemIds));
            appendAllItems(items, countPendingTypesettingProductionPieces(query, false, orderItemIds),
                    (offset, limit) -> findPendingProductionPieceItems(query, false, offset, limit, orderItemIds));
        }
        if (!queryPartOnly && !queryProductionPiecesByRoute && !filterByOrderNames) {
            if (queryTypesettingOnly) {
                appendAllItems(items, countPendingTypesettingInfos(query, null),
                        (offset, limit) -> findPendingTypesettingItems(query, null, offset, limit));
            } else {
                appendAllItems(items, countPendingTypesettingInfos(query, true),
                        (offset, limit) -> findPendingTypesettingItems(query, true, offset, limit));
                appendAllItems(items, countPendingTypesettingInfos(query, false),
                        (offset, limit) -> findPendingTypesettingItems(query, false, offset, limit));
            }
        }
        return items;
    }

    private boolean hasOrderNameFilter(TypesettingQuery query) {
        return StringUtils.isNotBlank(query.getCustomerName()) || StringUtils.isNotBlank(query.getOrgName());
    }

    private List<String> resolveOrderNameItemIds(TypesettingQuery query) {
        return timeMongoQuery("findItemIdsByOrderNames", () -> orderItemService.findItemIdsByOrderNames(
                query.getManufacturerMetaId(), query.getCustomerName(), query.getOrgName()));
    }

    private void appendAllItems(List<TypesettingProductionPieceVO> target, long total,
            BiFunction<Long, Integer, List<TypesettingProductionPieceVO>> loader) {
        final int batchSize = 500;
        for (long offset = 0; offset < total; offset += batchSize) {
            int limit = (int) Math.min(batchSize, total - offset);
            target.addAll(loader.apply(offset, limit));
        }
    }

    private int appendPageBucket(List<TypesettingProductionPieceVO> pageItems, long[] skipped, int remaining,
            long bucketTotal, BiFunction<Long, Integer, List<TypesettingProductionPieceVO>> loader) {
        if (remaining <= 0) {
            return 0;
        }
        if (skipped[0] >= bucketTotal) {
            skipped[0] -= bucketTotal;
            return remaining;
        }
        int limit = (int) Math.min(remaining, bucketTotal - skipped[0]);
        List<TypesettingProductionPieceVO> loaded = loader.apply(skipped[0], limit);
        skipped[0] = 0;
        pageItems.addAll(loaded);
        return remaining - loaded.size();
    }

    private long countPendingTypesettingInfos(TypesettingQuery query, Boolean urgent) {
        return timeMongoQuery("countPendingTypesettingInfos", () ->
                domainTypesettingService.countPendingTypesettingByProcessingConditions(
                        query.getManufacturerMetaId(), query.getMaterialName(), query.getProcessingName(),
                        query.getStartTime(), query.getEndTime(), urgent, true));
    }

    private List<TypesettingProductionPieceVO> findPendingTypesettingItems(
            TypesettingQuery query, Boolean urgent, long offset, int limit) {
        List<TypesettingInfo> infos = timeMongoQuery("findPendingTypesettingInfos", () ->
                domainTypesettingService.findPendingTypesettingByProcessingConditions(
                        query.getManufacturerMetaId(), query.getMaterialName(), query.getProcessingName(),
                        query.getStartTime(), query.getEndTime(), urgent, true, offset, limit));
        return infos.stream().map(TypesettingProductionPieceVO::fromTypesettingInfo).toList();
    }

    private List<TypesettingProductionPieceVO> findPendingProductionPieceItems(
            TypesettingQuery query, boolean urgent, long offset, int limit, Collection<String> orderItemIds) {
        List<ProductionPiece> pieces = findPendingTypesettingProductionPieces(query, urgent, offset, limit, orderItemIds);
        Map<String, OrderInfo> orders = loadOrdersForPieces(pieces);
        List<TypesettingProductionPieceVO> items = new ArrayList<>(pieces.size());
        for (ProductionPiece piece : pieces) {
            TypesettingProductionPieceVO item = TypesettingProductionPieceVO.fromProductionPiece(piece);
            applyOrderInfo(item, piece, query, orders);
            items.add(item);
        }
        return items;
    }

    /**
     * 查询仍有待排版数量的零件。
     * <p>
     * 生产中的零件可能同时在多个工序节点保有数量。先通过顶层“生产中”状态缩小数据库
     * 查询范围，再由调用方根据“待排版”节点的 pieceQuantity 过滤。
     *
     * @param query 查询条件
     * @return 符合基础条件的生产零件
     */
    private List<ProductionPiece> findPendingTypesettingProductionPieces(
            TypesettingQuery query, boolean urgent, long offset, int limit, Collection<String> orderItemIds) {
        return timeMongoQuery("findPendingTypesettingProductionPieces", () ->
                productionPieceService.findPendingTypesettingPiecesByProcessingConditions(
                        query.getManufacturerMetaId(),
                        query.getMaterialName(),
                        query.getProcessingName(),
                        query.getOrderItemId(),
                        orderItemIds,
                        query.getRouteId(),
                        query.getStartTime(),
                        query.getEndTime(),
                        urgent,
                        offset,
                        limit
                ));
    }

    private long countPendingTypesettingProductionPieces(TypesettingQuery query, boolean urgent, Collection<String> orderItemIds) {
        return timeMongoQuery("countPendingTypesettingProductionPieces", () ->
                productionPieceService.countPendingTypesettingPiecesByProcessingConditions(
                        query.getManufacturerMetaId(), query.getMaterialName(), query.getProcessingName(),
                        query.getOrderItemId(), orderItemIds, query.getRouteId(), query.getStartTime(), query.getEndTime(), urgent));
    }

    /**
     * 按 typesettingId / orderId / orderItemId 之一全量查询待排版对象。
     */
    public List<TypesettingProductionPieceVO> findTypesettingAndProductionPiecesById(TypesettingQuery query) {
        if (query == null) {
            throw new IllegalArgumentException("查询参数不能为空");
        }
        if (StringUtils.isBlank(query.getManufacturerMetaId())) {
            throw new IllegalArgumentException("manufacturerMetaId 不能为空");
        }
        validateSingleTypesettingScopedId(query);

        List<TypesettingProductionPieceVO> items;
        if (StringUtils.isNotBlank(query.getTypesettingId())) {
            items = findPendingTypesettingItemsByTypesettingId(query);
        } else {
            items = findPendingProductionPieceItemsByOrderScope(query);
        }
        sortTypesettingProductionPiecesByCreateTime(items);
        return items;
    }

    private void validateSingleTypesettingScopedId(TypesettingQuery query) {
        int idCount = 0;
        if (StringUtils.isNotBlank(query.getTypesettingId())) {
            idCount++;
        }
        if (StringUtils.isNotBlank(query.getOrderId())) {
            idCount++;
        }
        if (StringUtils.isNotBlank(query.getOrderItemId())) {
            idCount++;
        }
        if (idCount != 1) {
            throw new IllegalArgumentException("typesettingId、orderId、orderItemId 必须且只能传一个");
        }
    }

    private List<TypesettingProductionPieceVO> findPendingTypesettingItemsByTypesettingId(TypesettingQuery query) {
        List<TypesettingInfo> typesettingInfos = domainTypesettingService.findPendingByTypesettingId(
                query.getManufacturerMetaId(),
                query.getTypesettingId().trim(),
                query.getMaterialName(),
                query.getProcessingName(),
                query.getStartTime(),
                query.getEndTime()
        );
        return typesettingInfos.stream()
                .filter(Objects::nonNull)
                .map(TypesettingProductionPieceVO::fromTypesettingInfo)
                .collect(Collectors.toList());
    }

    private List<TypesettingProductionPieceVO> findPendingProductionPieceItemsByOrderScope(TypesettingQuery query) {
        List<String> orderItemIds = StringUtils.isNotBlank(query.getOrderId())
                ? findOrderItemIdsByOrderId(query.getOrderId(), query.getManufacturerMetaId())
                : Collections.singletonList(query.getOrderItemId());

        List<ProductionPiece> matchedPieces = productionPieceService.findPendingTypesettingPiecesByOrderItemIds(
                query.getManufacturerMetaId(), orderItemIds, query.getMaterialName(), query.getProcessingName(),
                query.getRouteId(), query.getStartTime(), query.getEndTime());

        List<TypesettingProductionPieceVO> items = new ArrayList<>();
        Map<String, OrderInfo> orders = loadOrdersForPieces(matchedPieces);
        for (ProductionPiece piece : matchedPieces) {
            TypesettingProductionPieceVO vo = TypesettingProductionPieceVO.fromProductionPiece(piece);
            applyOrderInfo(vo, piece, query, orders);
            items.add(vo);
        }
        return items;
    }

    private List<String> findOrderItemIdsByOrderId(String orderId, String manufacturerMetaId) {
        if (StringUtils.isBlank(orderId)) {
            return Collections.emptyList();
        }
        List<String> orderItemIds = new ArrayList<>();
        int current = 1;
        while (true) {
            List<OrderItem> orderItems = orderItemService.findByOrderId(orderId.trim(), manufacturerMetaId, current, 100);
            if (orderItems == null || orderItems.isEmpty()) {
                break;
            }
            orderItems.stream()
                    .map(OrderItem::getOrderItemId)
                    .filter(StringUtils::isNotBlank)
                    .forEach(orderItemIds::add);
            if (orderItems.size() < 100) {
                break;
            }
            current++;
        }
        return orderItemIds;
    }

    private boolean matchesTypesettingId(String candidate, String requestTypesettingId) {
        if (StringUtils.isBlank(requestTypesettingId)) {
            return true;
        }
        if (StringUtils.isBlank(candidate)) {
            return false;
        }
        return candidate.trim().equals(requestTypesettingId.trim());
    }

    private void applyOrderInfo(TypesettingProductionPieceVO vo, ProductionPiece piece,
            TypesettingQuery query, Map<String, OrderInfo> orders) {
        if (StringUtils.isBlank(piece.getOrderItemId())) {
            return;
        }
        OrderInfo order = orders.get(piece.getOrderItemId().trim());
        if (order == null) {
            return;
        }
        vo.setOrgInfo(order.getOrgInfo());
        vo.setCustomer(order.getCustomer());
        if (Boolean.TRUE.equals(query.getECommerceMmodel()) && StringUtils.isNotBlank(order.getOrderId())) {
            vo.setGroupId(order.getOrderId());
        }
    }

    /** 批量加载订单项和订单，同时用于客户信息与电商分组，避免逐件查询。 */
    private Map<String, OrderInfo> loadOrdersForPieces(List<ProductionPiece> pieces) {
        Set<String> itemIds = pieces.stream()
                .filter(Objects::nonNull)
                .map(ProductionPiece::getOrderItemId)
                .filter(StringUtils::isNotBlank)
                .map(String::trim)
                .collect(Collectors.toSet());
        if (itemIds.isEmpty()) {
            return Collections.emptyMap();
        }
        List<OrderItem> orderItems = timeMongoQuery("findOrderItemsForTypesettingPieces",
                () -> orderItemService.findByOrderItemIds(itemIds));
        Set<String> orderIds = orderItems.stream().filter(Objects::nonNull)
                .map(OrderItem::getOrderId).filter(StringUtils::isNotBlank).collect(Collectors.toSet());
        Map<String, OrderInfo> ordersById = new HashMap<>();
        if (!orderIds.isEmpty()) {
            for (OrderInfo order : timeMongoQuery("findOrdersForTypesettingPieces",
                    () -> orderInfoService.findByOrderIds(orderIds))) {
                if (order != null) {
                    ordersById.put(order.getOrderId(), order);
                }
            }
        }
        Map<String, OrderInfo> result = new HashMap<>();
        for (OrderItem item : orderItems) {
            if (item == null) {
                continue;
            }
            OrderInfo order = ordersById.get(item.getOrderId());
            if (order == null) {
                // 保留订单文档缺失时已有的电商分组行为。
                order = new OrderInfo();
                order.setOrderId(item.getOrderId());
            }
            if (StringUtils.isNotBlank(item.getOrderItemId())) {
                result.put(item.getOrderItemId().trim(), order);
            }
            // 兼容历史数据使用 MongoDB 主键引用订单项。
            if (StringUtils.isNotBlank(item.getId())) {
                result.put(item.getId().trim(), order);
            }
        }
        return result;
    }

    private <T> T timeTypesettingListStep(String stepName, Supplier<T> stepAction) {
        long start = System.nanoTime();
        try {
            return stepAction.get();
        } finally {
            long elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
            log.info("listTypesettingAndProductionPieces step completed: step={}, elapsedMs={}",
                    stepName, elapsedMs);
        }
    }

    /**
     * 仅对本列表接口显式发起的 MongoDB 查询计时，避免注册影响全局的驱动监听器。
     */
    private <T> T timeMongoQuery(String queryName, Supplier<T> queryAction) {
        long start = System.nanoTime();
        try {
            return queryAction.get();
        } finally {
            log.info("listTypesettingAndProductionPieces MongoDB query completed: query={}, elapsedMs={}",
                    queryName, (System.nanoTime() - start) / 1_000_000.0);
        }
    }

    /**
     * 加急工件优先，同一优先级内按创建时间正序排列；创建时间缺失的数据放在最后。
     */
    private void sortTypesettingProductionPiecesByCreateTime(List<TypesettingProductionPieceVO> items) {
        items.sort(Comparator
                .comparing((TypesettingProductionPieceVO item) -> Boolean.TRUE.equals(item.getIsUrgent()))
                .reversed()
                .thenComparing(
                        TypesettingProductionPieceVO::getCreateTime,
                        Comparator.nullsLast(Comparator.naturalOrder())));
    }

    /**
     * 查询排版规格。
     * <p>
     * 入参仅依赖待排版 cell：同批 cell 必须使用同一种材料；存在覆板工艺时，同批 cell 必须都包含覆板工艺。
     * 覆板且全部为零件时使用工厂已启用的覆板规格，其余场景按材料展开尺寸查询规格。
     */
    public List<TypesettingLayoutSpecVO> listLayoutSpecs(LayoutConfirmRequest request) {
        List<TypesettingProductionPieceVO> typesettingCells = request == null ? null : request.getTypesettingCells();
        if (CollectionUtils.isEmpty(typesettingCells)) {
            throw new IllegalArgumentException("排版对象不能为空");
        }

        // 在返回可选规格前校验本次参与排版的零件所属订单，避免用户选完规格、确认排版时
        // 才得知同订单仍有零件正在生成。
        ensureProductionPiecesGenerated(loadSelectedProductionPieces(typesettingCells));

        String materialId = resolveSameMaterialId(typesettingCells);
        String rmfId = resolveRequestManufacturerMetaId(request);
        boolean hasCoverBoard = typesettingCells.stream().anyMatch(this::hasCoverBoardNode);
        if (hasCoverBoard) {
            for (TypesettingProductionPieceVO cell : typesettingCells) {
                if (!hasCoverBoardNode(cell)) {
                    throw new IllegalArgumentException(buildCoverBoardMissingMessage(cell));
                }
            }
        }
        boolean useCoverBoardSpecs = hasCoverBoard && typesettingCells.stream()
                .allMatch(cell -> TypesettingSourceType.PART.getCode().equals(cell.getSourceType()));
        List<TypesettingLayoutSpecVO> layoutSpecs = useCoverBoardSpecs
                ? layoutSpecService.listBindings(rmfId, LayoutSpecUseType.COVER_BOARD, true).stream()
                        .map(item -> item.layoutSpec())
                        .map(spec -> new TypesettingLayoutSpecVO(spec.getName(), spec.getWidth(), spec.getHeight()))
                        .toList()
                : listLayoutSpecsByMaterialId(materialId, rmfId);

        // 首次排版中任意一个 cell 包含“双面对裱”或“覆双面”工艺时，需要限制规格高度并去重；
        // 二次排版已有印版规格，不再重置高度。
        if (hasAnyDoubleSideMountNode(typesettingCells) && !hasTypesettingSourceCell(typesettingCells)) {
            return limitLayoutSpecHeightAndDistinct(layoutSpecs, 2400);
        }
        return layoutSpecs;
    }

    private List<ProductionPiece> loadSelectedProductionPieces(List<TypesettingProductionPieceVO> typesettingCells) {
        return typesettingCells.stream()
                .filter(Objects::nonNull)
                .filter(cell -> TypesettingSourceType.PART.getCode().equals(cell.getSourceType()))
                .map(TypesettingProductionPieceVO::getSourceId)
                .filter(StringUtils::isNotBlank)
                .distinct()
                .map(productionPieceService::findById)
                .filter(Objects::nonNull)
                .collect(Collectors.toList());
    }

    private String resolveSameMaterialId(List<TypesettingProductionPieceVO> typesettingCells) {
        String materialId = null;
        for (TypesettingProductionPieceVO cell : typesettingCells) {
            String currentMaterialId = getLayoutSpecMaterialId(cell);
            if (StringUtils.isBlank(currentMaterialId)) {
                throw new IllegalArgumentException("材料ID不能为空");
            }
            if (materialId == null) {
                materialId = currentMaterialId;
                continue;
            }
            if (!Objects.equals(materialId, currentMaterialId)) {
                throw new IllegalArgumentException("材料不同，不能排版");
            }
        }
        return materialId;
    }

    private String getLayoutSpecMaterialId(TypesettingProductionPieceVO cell) {
        if (cell == null || cell.getMaterialConfig() == null) {
            return null;
        }
        if (isMirrorTypesettingCell(cell)) {
            String oriMaterialId = normalizeToNull(cell.getOriMaterialId());
            if (StringUtils.isBlank(oriMaterialId)) {
                oriMaterialId = normalizeToNull(getMaterialConfigField(cell.getMaterialConfig(), "oriMaterialId"));
            }
            if (StringUtils.isNotBlank(oriMaterialId)) {
                return oriMaterialId;
            }
        }
        return normalizeToNull(cell.getMaterialConfig().getMaterialId());
    }

    private boolean isMirrorTypesettingCell(TypesettingProductionPieceVO cell) {
        if (cell == null || !TypesettingSourceType.TYPESETTING.getCode().equals(cell.getSourceType())) {
            return false;
        }
        return isMirrorTypesettingId(cell.getGroupId())
                || isMirrorTypesettingId(cell.getId())
                || isMirrorTypesettingId(cell.getSourceId());
    }

    private String normalizeToNull(Object value) {
        if (value == null) {
            return null;
        }
        String text = String.valueOf(value).trim();
        return text.isEmpty() ? null : text;
    }

    private Object getMaterialConfigField(MaterialConfig materialConfig, String fieldName) {
        if (materialConfig == null || StringUtils.isBlank(fieldName)) {
            return null;
        }
        String getterName = "get" + Character.toUpperCase(fieldName.charAt(0)) + fieldName.substring(1);
        try {
            return materialConfig.getClass().getMethod(getterName).invoke(materialConfig);
        } catch (Exception ignored) {
            return null;
        }
    }

    private String resolveRequestManufacturerMetaId(LayoutConfirmRequest request) {
        if (request == null || StringUtils.isBlank(request.getManufacturerMetaId())) {
            throw new IllegalArgumentException("工厂ID不能为空");
        }
        return request.getManufacturerMetaId().trim();
    }

    private boolean hasCoverBoardNode(TypesettingProductionPieceVO cell) {
        return hasProcedureNode(cell, "覆板");
    }

    private boolean hasAnyDoubleSideMountNode(List<TypesettingProductionPieceVO> typesettingCells) {
        return typesettingCells.stream()
                .anyMatch(this::hasDoubleSideMountNode);
    }

    private boolean hasTypesettingSourceCell(List<TypesettingProductionPieceVO> typesettingCells) {
        return typesettingCells.stream()
                .filter(Objects::nonNull)
                .anyMatch(cell -> TypesettingSourceType.TYPESETTING.getCode().equals(cell.getSourceType()));
    }

    private boolean hasDoubleSideMountNode(TypesettingProductionPieceVO cell) {
        return cell != null
                && ProcedureFlowNodeMatcher.hasDoubleSideMountingNode(cell.getProcedureFlow());
    }

    private boolean hasProcedureNode(TypesettingProductionPieceVO cell, String... nodeNames) {
        return cell != null && hasProcedureNode(cell.getProcedureFlow(), nodeNames);
    }

    private boolean hasProcedureNode(ProcedureFlow procedureFlow, String... nodeNames) {
        if (procedureFlow == null || CollectionUtils.isEmpty(procedureFlow.getNodes())) {
            return false;
        }
        Set<String> targetNodeNames = Arrays.stream(nodeNames).collect(Collectors.toSet());
        return procedureFlow.getNodes().stream()
                .anyMatch(node -> node != null && targetNodeNames.contains(node.getNodeName()));
    }

    private List<TypesettingLayoutSpecVO> limitLayoutSpecHeightAndDistinct(List<TypesettingLayoutSpecVO> layoutSpecs, int maxHeight) {
        if (CollectionUtils.isEmpty(layoutSpecs)) {
            return Collections.emptyList();
        }
        Map<String, TypesettingLayoutSpecVO> layoutSpecMap = new LinkedHashMap<>();
        for (TypesettingLayoutSpecVO layoutSpec : layoutSpecs) {
            if (layoutSpec == null || layoutSpec.getWidth() == null || layoutSpec.getHeight() == null) {
                continue;
            }
            Integer width = layoutSpec.getWidth();
            Integer height = layoutSpec.getHeight() > maxHeight ? maxHeight : layoutSpec.getHeight();
            String name = width + "*" + height;
            layoutSpecMap.putIfAbsent(name, height.equals(layoutSpec.getHeight())
                    ? layoutSpec : new TypesettingLayoutSpecVO(name, width, height));
        }
        return new ArrayList<>(layoutSpecMap.values());
    }

    private String buildCoverBoardMissingMessage(TypesettingProductionPieceVO cell) {
        String sourceName = resolveCellDisplayName(cell);
        String sourceTypeName = TypesettingSourceType.TYPESETTING.getCode().equals(cell == null ? null : cell.getSourceType())
                ? "印版"
                : "零件";
        return sourceName + sourceTypeName + "不包含覆板工艺，不能排版";
    }

    private String resolveCellDisplayName(TypesettingProductionPieceVO cell) {
        if (cell == null) {
            return "";
        }
        if (StringUtils.isNotBlank(cell.getSourceId())) {
            return cell.getSourceId();
        }
        if (StringUtils.isNotBlank(cell.getId())) {
            return cell.getId();
        }
        if (StringUtils.isNotBlank(cell.getGroupId())) {
            return cell.getGroupId();
        }
        return "";
    }

    private List<TypesettingLayoutSpecVO> listLayoutSpecsByMaterialId(String materialId, String rmfId) {
        Map<String, MaterialDevelopedSizeResponse> developedSizeMap = findDevelopedSizeMapByMaterialIdOrEmpty(materialId, rmfId);
        if (CollectionUtils.isEmpty(developedSizeMap)) {
            return List.of(DEFAULT_DEVELOPED_SIZE_LAYOUT_SPEC);
        }

        Map<String, TypesettingLayoutSpecVO> layoutSpecMap = new LinkedHashMap<>();
        for (MaterialDevelopedSizeResponse developedSize : developedSizeMap.values()) {
            if (developedSize == null || developedSize.getWidth() == null || developedSize.getHeight() == null) {
                continue;
            }
            Integer width = toLayoutSpecSize(developedSize.getWidth());
            Integer height = toLayoutSpecSize(developedSize.getHeight());
            String name = width + "*" + height;
            layoutSpecMap.putIfAbsent(name, new TypesettingLayoutSpecVO(name, width, height));
        }

        if (layoutSpecMap.isEmpty()) {
            return List.of(DEFAULT_DEVELOPED_SIZE_LAYOUT_SPEC);
        }
        return new ArrayList<>(layoutSpecMap.values());
    }

    private Map<String, MaterialDevelopedSizeResponse> findDevelopedSizeMapByMaterialIdOrEmpty(String materialId, String rmfId) {
        try {
            return productCoreApiService.findDevelopedSizeMapByMaterialId(materialId, rmfId);
        } catch (RuntimeException e) {
            if (isDevelopedSizeNotFoundException(e)) {
                log.warn("材料展开尺寸不存在，使用默认排版规格，materialId={}, rmfId={}", materialId, rmfId, e);
                return Collections.emptyMap();
            }
            throw e;
        }
    }

    private boolean isDevelopedSizeNotFoundException(RuntimeException e) {
        String message = e.getMessage();
        return message != null && message.contains("获取材料展开尺寸失败") && message.contains("不存在");
    }

    private Integer toLayoutSpecSize(Double size) {
        return Math.toIntExact(Math.round(size));
    }

    /**
     * 查询所有排版方式（完整对象）
     */
    public List<TypesettingLayoutModeVO> listLayoutModes() {
        return Arrays.stream(TypesettingLayoutMode.values())
                .filter(TypesettingLayoutMode::isQueryable)
                .map(TypesettingLayoutModeVO::from)
                .collect(Collectors.toList());
    }

    /**
     * 分页查询排版处理中、排版中、待确认及处理失败的排版信息。
     * @param manufacturerMetaId 厂商元数据ID
     * @param typesettingId 排版编号（支持模糊匹配）
     * @param materialId 材料 ID
     * @param current 当前页码
     * @param size 每页大小
     * @return 分页结果
     */
    public PagedResult<TypesettingInfo> findConfirmingTypesetting(String manufacturerMetaId, String typesettingId,
                                                                  String materialId, int current, int size) {
        if (StringUtils.isBlank(manufacturerMetaId)) {
            throw new IllegalArgumentException("manufacturerMetaId 不能为空");
        }
        if (current < 1) {
            current = 1;
        }
        if (size < 1 || size > 100) {
            size = 20;
        }

        List<String> statuses = List.of(
                TypesettingStatus.CONFIRMING.getCode(),
                TypesettingStatus.IN_PROGRESS.getCode(),
                TypesettingStatus.LAYOUT_PROCESSING.getCode(),
                TypesettingStatus.FAILED.getCode());
        List<TypesettingInfo> allTypesettingInfos = new ArrayList<>(
                domainTypesettingService.findByStatusesFromPrimary(manufacturerMetaId, statuses, materialId));

        if (StringUtils.isNotBlank(typesettingId)) {
            String keyword = typesettingId.trim().toLowerCase();
            allTypesettingInfos = allTypesettingInfos.stream()
                    .filter(info -> StringUtils.isNotBlank(info.getTypesettingId())
                            && info.getTypesettingId().toLowerCase().contains(keyword))
                    .collect(Collectors.toList());
        }

        allTypesettingInfos.sort(Comparator
                .comparing((TypesettingInfo info) -> Boolean.TRUE.equals(info.getIsUrgent()))
                .reversed()
                .thenComparing(TypesettingInfo::getCreateTime,
                        Comparator.nullsLast(Comparator.reverseOrder()))
                .thenComparingInt(info -> statuses.indexOf(info.getStatus())));

        int fromIndex = Math.min((current - 1) * size, allTypesettingInfos.size());
        int toIndex = Math.min(fromIndex + size, allTypesettingInfos.size());
        List<TypesettingInfo> pagedTypesettingInfos = allTypesettingInfos.subList(fromIndex, toIndex);
        for (TypesettingInfo typesettingInfo : pagedTypesettingInfos) {
            if (typesettingInfo == null || typesettingInfo.getElement() == null) {
                continue;
            }
            typesettingInfo.getElement().setWidth(ceilBigDecimal(typesettingInfo.getElement().getWidth()));
            typesettingInfo.getElement().setHeight(ceilBigDecimal(typesettingInfo.getElement().getHeight()));
        }
        fillTypesettingSourceCellPreviewUrls(pagedTypesettingInfos);
        fillLayoutModeDescription(pagedTypesettingInfos);

        long total = allTypesettingInfos.size();

        return new PagedResult<>(pagedTypesettingInfos, total, size, current);
    }

    /**
     * 查询待排版列表中全部印版使用的材料，并按材料 ID 去重。
     */
    public List<TypesettingMaterialVO> findPendingTypesettingMaterials(String manufacturerMetaId) {
        if (StringUtils.isBlank(manufacturerMetaId)) {
            throw new IllegalArgumentException("manufacturerMetaId 不能为空");
        }
        List<TypesettingInfo> items = domainTypesettingService.findMaterialsByStatuses(
                manufacturerMetaId, List.of(TypesettingStatus.PENDING.getCode()));
        Map<String, String> materials = new LinkedHashMap<>();
        for (TypesettingInfo item : items == null ? Collections.<TypesettingInfo>emptyList() : items) {
            if (item == null || item.getMaterialConfig() == null
                    || StringUtils.isBlank(item.getMaterialConfig().getMaterialId())) {
                continue;
            }
            String materialName = item.getMaterialConfig().getMaterialSnapshot() == null
                    ? null : item.getMaterialConfig().getMaterialSnapshot().getName();
            materials.putIfAbsent(item.getMaterialConfig().getMaterialId(), materialName);
        }
        return materials.entrySet().stream()
                .map(entry -> new TypesettingMaterialVO(entry.getKey(), entry.getValue()))
                .collect(Collectors.toList());
    }

    /**
     * 为待确认排版来源单元补充预览地址。
     * <ul>
     *   <li>生产工件：读取 productionPiece.productImageFile.filePreview.preview；</li>
     *   <li>印版：读取 source typesetting.element.nestedSvg。</li>
     * </ul>
     */
    private void fillTypesettingSourceCellPreviewUrls(List<TypesettingInfo> typesettingInfos) {
        if (typesettingInfos == null || typesettingInfos.isEmpty()) {
            return;
        }
        Map<String, String> productionPiecePreviewUrlCache = new HashMap<>();
        Map<String, String> typesettingPreviewUrlCache = new HashMap<>();
        for (TypesettingInfo typesettingInfo : typesettingInfos) {
            if (typesettingInfo == null || typesettingInfo.getTypesettingCells() == null) {
                continue;
            }
            for (TypesettingSourceCell cell : typesettingInfo.getTypesettingCells()) {
                if (cell == null || StringUtils.isBlank(cell.getSourceType()) || StringUtils.isBlank(cell.getSourceId())) {
                    continue;
                }
                if (TypesettingSourceType.PART.getCode().equals(cell.getSourceType())) {
                    cell.setPreviewUrl(productionPiecePreviewUrlCache.computeIfAbsent(
                            cell.getSourceId(), this::resolveProductionPiecePreviewUrl));
                } else if (TypesettingSourceType.TYPESETTING.getCode().equals(cell.getSourceType())) {
                    cell.setPreviewUrl(typesettingPreviewUrlCache.computeIfAbsent(
                            cell.getSourceId(), this::resolveTypesettingPreviewUrl));
                }
            }
        }
    }

    private String resolveProductionPiecePreviewUrl(String productionPieceId) {
        if (StringUtils.isBlank(productionPieceId)) {
            return null;
        }
        ProductionPiece productionPiece = productionPieceService.findById(productionPieceId);
        if (productionPiece == null
                || productionPiece.getProductImageFile() == null
                || productionPiece.getProductImageFile().getFilePreview() == null) {
            return null;
        }
        return productionPiece.getProductImageFile().getFilePreview().getPreview();
    }

    private String resolveTypesettingPreviewUrl(String typesettingInfoId) {
        if (StringUtils.isBlank(typesettingInfoId)) {
            return null;
        }
        TypesettingInfo sourceTypesetting = domainTypesettingService.findById(typesettingInfoId);
        if (sourceTypesetting == null || sourceTypesetting.getElement() == null) {
            return null;
        }
        return sourceTypesetting.getElement().getNestedSvg();
    }

    /**
     * 根据 typesettingId 全量查询待确认排版数据，包含对应的 -Mirror 数据。
     */
    public List<TypesettingInfo> findConfirmingTypesettingByTypesettingId(String manufacturerMetaId, String typesettingId) {
        if (StringUtils.isBlank(manufacturerMetaId)) {
            throw new IllegalArgumentException("manufacturerMetaId 不能为空");
        }
        if (StringUtils.isBlank(typesettingId)) {
            throw new IllegalArgumentException("typesettingId 不能为空");
        }
        List<TypesettingInfo> confirmingTypesettingInfos = domainTypesettingService.findTypesettingByConditions(
                manufacturerMetaId,
                TypesettingStatus.CONFIRMING.getCode(),
                null,
                null,
                1,
                Integer.MAX_VALUE
        );
        List<TypesettingInfo> result = confirmingTypesettingInfos == null
                ? new ArrayList<>()
                : confirmingTypesettingInfos.stream()
                .filter(info -> info != null && matchesTypesettingId(info.getTypesettingId(), typesettingId))
                .collect(Collectors.toList());
        result.sort(Comparator
                .comparing((TypesettingInfo info) -> Boolean.TRUE.equals(info.getIsUrgent()))
                .reversed()
                .thenComparing(TypesettingInfo::getCreateTime,
                        Comparator.nullsLast(Comparator.reverseOrder())));
        for (TypesettingInfo typesettingInfo : result) {
            if (typesettingInfo == null || typesettingInfo.getElement() == null) {
                continue;
            }
            typesettingInfo.getElement().setWidth(ceilBigDecimal(typesettingInfo.getElement().getWidth()));
            typesettingInfo.getElement().setHeight(ceilBigDecimal(typesettingInfo.getElement().getHeight()));
        }
        fillLayoutModeDescription(result);
        return result;
    }

    /**
     * 为待确认列表响应补充排版方式业务描述，同时保留 layoutMode 编码。
     */
    private void fillLayoutModeDescription(List<TypesettingInfo> typesettingInfos) {
        if (typesettingInfos == null || typesettingInfos.isEmpty()) {
            return;
        }
        for (TypesettingInfo typesettingInfo : typesettingInfos) {
            if (typesettingInfo == null || StringUtils.isBlank(typesettingInfo.getLayoutMode())) {
                continue;
            }
            typesettingInfo.setDescription(TypesettingLayoutMode.fromCode(typesettingInfo.getLayoutMode()).getDescription());
        }
    }

    private int getPendingTypesettingQuantity(ProductionPiece piece) {
        if (piece == null || piece.getProcedureFlow() == null || piece.getProcedureFlow().getNodes() == null) {
            return 0;
        }
        for (ProcedureFlowNode node : piece.getProcedureFlow().getNodes()) {
            if (node != null && "待排版".equals(node.getNodeName())) {
                return node.getPieceQuantity() == null ? 0 : node.getPieceQuantity();
            }
        }
        return 0;
    }

    /**
     * 并发备注：
     * toLayout 会扣减来源零件的“待排版”数量或来源印版的剩余数量。
     * 同一个来源对象同一时间只允许一个请求进入，避免两个人同时排版同一个零件/印版导致重复扣减或重复提交算法任务。
     */
    private List<String> buildToLayoutOperationLockKeys(LayoutConfirmRequest request) {
        if (request == null || CollectionUtils.isEmpty(request.getTypesettingCells())) {
            return Collections.emptyList();
        }
        return request.getTypesettingCells().stream()
                .filter(Objects::nonNull)
                .filter(cell -> !Integer.valueOf(0).equals(cell.getQuantity()))
                .filter(cell -> StringUtils.isNotBlank(cell.getSourceType()) && StringUtils.isNotBlank(cell.getSourceId()))
                .map(cell -> TypesettingSourceType.TYPESETTING.getCode().equals(cell.getSourceType())
                        ? buildTypesettingOperationLockKey(cell.getSourceId())
                        : TYPESETTING_OPERATION_LOCK_PREFIX + "source:" + cell.getSourceType() + ":" + cell.getSourceId())
                .distinct()
                .sorted()
                .collect(Collectors.toList());
    }

    /**
     * 并发备注：
     * 排版、确认、下发、回调和释放统一使用排版记录锁；同时锁定数据库 ID 和业务 typesettingId，
     * 避免不同接口使用不同标识时绕过同一印版的互斥保护。
     */
    private String buildTypesettingOperationLockKey(String id) {
        return TYPESETTING_OPERATION_LOCK_PREFIX + "typesetting:" + id;
    }

    private String buildNestingCallbackLockKey(String typesettingId) {
        return TYPESETTING_OPERATION_LOCK_PREFIX + "nestingCallback:" + typesettingId;
    }

    private List<String> buildTypesettingOperationLockKeys(TypesettingInfo info, String requestedId) {
        return Stream.of(requestedId,
                        info == null ? null : info.getId(),
                        info == null ? null : info.getTypesettingId())
                .filter(StringUtils::isNotBlank)
                .map(this::buildTypesettingOperationLockKey)
                .distinct()
                .sorted()
                .toList();
    }

    private String acquireOperationLocks(List<String> lockKeys, String failureMessage) {
        if (CollectionUtils.isEmpty(lockKeys)) {
            return null;
        }
        String token = UUID.randomUUID().toString();
        List<String> acquiredKeys = new ArrayList<>();
        try {
            for (String lockKey : lockKeys) {
                Boolean acquired = redisTemplate.opsForValue().setIfAbsent(
                        lockKey,
                        token,
                        TYPESETTING_OPERATION_LOCK_EXPIRE_MINUTES,
                        TimeUnit.MINUTES
                );
                if (!Boolean.TRUE.equals(acquired)) {
                    throw new IllegalStateException(failureMessage);
                }
                acquiredKeys.add(lockKey);
            }
            return token;
        } catch (RuntimeException ex) {
            releaseOperationLocks(acquiredKeys, token);
            throw ex;
        }
    }

    private void releaseOperationLocks(List<String> lockKeys, String token) {
        if (CollectionUtils.isEmpty(lockKeys) || StringUtils.isBlank(token)) {
            return;
        }
        // 当前 MongoDB 部署为 standalone，不支持 Spring Mongo 事务；这里不注册事务同步，
        // 避免触发 “Transaction numbers are only allowed on a replica set member or mongos”。
        // 方法内数据库写入完成后再进入 finally 释放锁，仍可保证同一来源/同一排版记录的并发请求串行执行。
        releaseOperationLocksImmediately(lockKeys, token);
    }

    private void releaseOperationLocksImmediately(List<String> lockKeys, String token) {
        DefaultRedisScript<Long> releaseScript = new DefaultRedisScript<>();
        releaseScript.setResultType(Long.class);
        releaseScript.setScriptText(
                "if redis.call('get', KEYS[1]) == ARGV[1] then " +
                        "return redis.call('del', KEYS[1]) " +
                        "else return 0 end"
        );
        for (String lockKey : lockKeys) {
            try {
                redisTemplate.execute(releaseScript, Collections.singletonList(lockKey), token);
            } catch (Exception ex) {
                log.warn("释放排版操作锁失败，lockKey={}", lockKey, ex);
            }
        }
    }

    private void ensureTypesettingStatus(TypesettingInfo typesettingInfo, TypesettingStatus expectedStatus, String message) {
        if (typesettingInfo == null || expectedStatus == null) {
            return;
        }
        if (!expectedStatus.getCode().equals(typesettingInfo.getStatus())) {
            throw new IllegalStateException(message + "，当前状态：" + typesettingInfo.getStatus());
        }
    }

    /**
     * 确认排版：校验材料和工艺，调用 API 生成排版结果，并更新生产工件状态
     * @return 排版结果
     */
    public LayoutConfirmResult toLayout(LayoutConfirmRequest request) {
        return toLayout(request, new TypesettingInfo());
    }

    public void testNormalizedShapedLayout(String orderId, String requestId, String authenticatedManufacturerMetaId) {
        NormalizedLayoutInput input = prepareNormalizedLayout(orderId, authenticatedManufacturerMetaId);
        LayoutConfirmRequest request = input.request();
        List<ProductionPiece> pieces = input.pieces();
        List<TypesettingInfo> sourcePlates = List.of();
        if (sublimationLayoutValidationEnabled) {
            requireSuccessfulLayoutValidation(validateSublimationLayout(pieces, sourcePlates, request.getLayoutMode()));
        }
        validateNormalizedMirrorImages(pieces);
        requireSuccessfulLayoutValidation(validateFilmConsistency(pieces, sourcePlates));
        validateAndBuildCommonProcedureFlow(pieces, sourcePlates);
        requireSuccessfulLayoutValidation(validateMaterials(pieces));
        requireSuccessfulLayoutValidation(validateSpecialProcedureMaterials(pieces));
        validateCellSizeAgainstContainers(request, pieces, sourcePlates, TypesettingLayoutMode.NORMALIZED_SHAPED_TYPESETTING);

        algorithmCoreApiService.generateTestNestedFilesAsync(
                buildNestingRequest(request, requestId, pieces, sourcePlates, normalizedLayoutCallbackUrl(), false));
    }

    private String normalizedLayoutCallbackUrl() {
        if (StringUtils.isNotBlank(generateNormalizedNestedFilesCallbackUrl)) {
            return generateNormalizedNestedFilesCallbackUrl.trim();
        }
        if (StringUtils.isBlank(generateNestedFilesCallbackUrl)) {
            throw new IllegalArgumentException("规范化排版回调地址未配置");
        }

        return replaceCallbackPath(generateNestedFilesCallbackUrl, NESTING_CALLBACK_PATH, NORMALIZED_LAYOUT_CALLBACK_PATH);
    }

    private String replaceCallbackPath(String callbackUrl, String originalPath, String newPath) {
        URI callback = URI.create(callbackUrl.trim());
        String path = StringUtils.removeEnd(callback.getRawPath(), "/");
        String contextPath = StringUtils.endsWith(path, originalPath) ? StringUtils.removeEnd(path, originalPath) : "";
        return UriComponentsBuilder.fromUri(callback).replacePath(contextPath + newPath).build(true).toUriString();
    }

    public AutoLayoutResult autoNormalizedLayout(String orderId, String authenticatedManufacturerMetaId) {
        LayoutConfirmRequest request = prepareNormalizedLayout(orderId, authenticatedManufacturerMetaId).request();
        LayoutConfirmResult result = toLayoutResult(request);
        if (!result.isSuccess()) {
            throw new IllegalArgumentException(result.getMessage());
        }
        return new AutoLayoutResult(result.getLayoutId(), request.getManufacturerMetaId(),
                result.getGraphicsTaskId(), "SUCCEEDED", true, true);
    }

    private NormalizedLayoutInput prepareNormalizedLayout(String orderId, String authenticatedManufacturerMetaId) {
        if (StringUtils.isBlank(orderId)) {
            throw new IllegalArgumentException("订单 ID 不能为空");
        }
        return prepareNormalizedLayout(orderId.trim(), authenticatedManufacturerMetaId,
                orderItemService.findAllByOrderId(orderId.trim()));
    }

    /** 自动触发必须覆盖整单。原按订单手动排版、预览仍允许只选择剩余的待排版零件。 */
    LayoutConfirmRequest completedOrderLayoutRequest(String orderId, String factory, List<OrderItem> items) {
        NormalizedLayoutInput input = prepareNormalizedLayout(orderId, factory, items);
        Set<String> covered = input.pieces().stream().map(ProductionPiece::getOrderItemId)
                .filter(StringUtils::isNotBlank).collect(Collectors.toSet());
        for (OrderItem item : items) {
            if (!covered.contains(item.getOrderItemId()) && !covered.contains(item.getId())) {
                throw new IllegalArgumentException("订单项缺少待排版零件：" + item.getOrderItemId());
            }
        }
        // 保持工作流重投时的参数顺序一致。
        input.request().getTypesettingCells().sort(Comparator.comparing(TypesettingProductionPieceVO::getSourceId));
        return input.request();
    }

    private NormalizedLayoutInput prepareNormalizedLayout(String orderId, String authenticatedManufacturerMetaId,
                                                         List<OrderItem> items) {
        List<String> orderItemIds = layoutOrderItemIds(items);
        if (orderItemIds.isEmpty()) {
            throw new IllegalArgumentException("订单下没有订单项");
        }

        List<ProductionPiece> pieces = new ArrayList<>();
        List<TypesettingProductionPieceVO> cells = new ArrayList<>();
        String manufacturerMetaId = null;
        for (ProductionPiece piece : productionPieceService.findByOrderItemIds(orderItemIds)) {
            int quantity = getPendingTypesettingQuantity(piece);
            if (quantity <= 0) {
                continue;
            }
            if (StringUtils.isBlank(piece.getManufacturerId()) || StringUtils.isBlank(piece.getId())) {
                throw new IllegalArgumentException("待排版工件缺少工厂 ID 或工件 ID");
            }
            if (authenticatedManufacturerMetaId != null && !authenticatedManufacturerMetaId.equals(piece.getManufacturerId())) {
                throw new IllegalArgumentException("只能排版本工厂的订单");
            }
            if (manufacturerMetaId != null && !manufacturerMetaId.equals(piece.getManufacturerId())) {
                throw new IllegalArgumentException("同一次排版的生产工件必须属于同一工厂");
            }
            manufacturerMetaId = piece.getManufacturerId();
            ProductionPiece layoutPiece = new ProductionPiece();
            BeanUtils.copyProperties(piece, layoutPiece);
            layoutPiece.setQuantity(quantity);
            pieces.add(layoutPiece);

            TypesettingProductionPieceVO cell = new TypesettingProductionPieceVO();
            cell.setSourceType(TypesettingSourceType.PART.getCode());
            cell.setSourceId(piece.getId());
            cell.setQuantity(quantity);
            cells.add(cell);
        }
        if (pieces.isEmpty()) {
            throw new IllegalArgumentException("订单下没有可排版的生产工件");
        }

        LayoutConfirmRequest request = new LayoutConfirmRequest();
        request.setManufacturerMetaId(manufacturerMetaId);
        request.setOrderId(orderId.trim());
        request.setLayoutMode(TypesettingLayoutMode.NORMALIZED_SHAPED_TYPESETTING.getCode());
        request.setTypesettingCells(cells);
        // 历史订单项可能未保存材料，优先使用订单项材料，缺失时从对应工件补取。
        Map<String, String> itemMaterials = new HashMap<>();
        for (OrderItem item : items) {
            if (item.getMaterial() != null && StringUtils.isNotBlank(item.getMaterial().getMaterialId())) {
                for (String id : layoutOrderItemIds(List.of(item))) {
                    itemMaterials.put(id, item.getMaterial().getMaterialId());
                }
            }
        }
        var materialIds = pieces.stream().map(piece -> itemMaterials.getOrDefault(piece.getOrderItemId(),
                piece.getMaterialConfig() == null ? null : piece.getMaterialConfig().getMaterialId())).toList();
        request.setContainers(layoutSpecService.normalizedSpecs(manufacturerMetaId, materialIds).stream()
                .map(spec -> new LayoutConfirmRequest.ContainerInfo(spec.getWidth(), spec.getHeight()))
                .distinct()
                .toList());
        return new NormalizedLayoutInput(request, pieces);
    }

    private List<String> layoutOrderItemIds(List<OrderItem> orderItems) {
        return orderItems.stream()
                .flatMap(item -> Stream.of(item.getOrderItemId(), item.getId()))
                .filter(StringUtils::isNotBlank)
                .distinct()
                .toList();
    }

    // 规范化排版按零件发送反面图，允许同版的其他零件仅有正面。
    static void validateNormalizedMirrorImages(List<ProductionPiece> pieces) {
        for (ProductionPiece piece : pieces) {
            List<MirrorConfig> configs = piece.getMirrorConfigs();
            if (!ProcedureFlowNodeMatcher.hasDoubleSideMountingNode(piece.getProcedureFlow())
                    && CollectionUtils.isEmpty(configs)) {
                continue;
            }
            if (CollectionUtils.isEmpty(configs) || configs.getFirst() == null || StringUtils.isBlank(configs.getFirst().getImg())) {
                throw new IllegalArgumentException("双面零件缺少反面图片：" + piece.getId());
            }
        }
    }

    private void requireSuccessfulLayoutValidation(String result) {
        if (!"PASS".equals(result)) {
            throw new IllegalArgumentException(result);
        }
    }

    private record NormalizedLayoutInput(LayoutConfirmRequest request, List<ProductionPiece> pieces) {
    }

    public record AutoLayoutResult(String layoutId, String manufacturerMetaId, String graphicsTaskId,
                                   String status, Boolean accepted, Boolean success) {
        public AutoLayoutResult(String layoutId, String manufacturerMetaId, String graphicsTaskId) {
            this(layoutId, manufacturerMetaId, graphicsTaskId, null, null, null);
        }
    }

    public LayoutConfirmRequest normalizedLayoutRequest(String orderId, String manufacturerMetaId) {
        return prepareNormalizedLayout(orderId, manufacturerMetaId).request();
    }

    public LayoutConfirmResult toLayoutResult(LayoutConfirmRequest request) {
        TypesettingResultInfo info = new TypesettingResultInfo();
        LayoutConfirmResult result = toLayout(request, info);
        if (result.isSuccess()) {
            result.setLayoutId(info.getTypesettingId());
        }
        return result;
    }

    private LayoutConfirmResult toLayout(LayoutConfirmRequest request, TypesettingInfo typesettingInfo) {
        try (var ignored = lockLayoutSources(request)) {
            return doToLayout(request, typesettingInfo);
        }
    }

    public interface LayoutSourceLock extends AutoCloseable {
        @Override
        void close();
    }

    /** 从预检开始持有来源锁，直到占用落库。发布前释放，避免执行线程与受理线程争用。 */
    public LayoutSourceLock lockLayoutSources(LayoutConfirmRequest request) {
        List<String> keys = buildToLayoutOperationLockKeys(request);
        String message = "排版对象正在处理中，请稍后重试";
        if (keys.size() <= 1) {
            String token = acquireOperationLocks(keys, message);
            return () -> releaseOperationLocks(keys, token);
        }
        // 每条命令只操作一个 key，兼容分片 Redis。部分成功或响应丢失时按 token 清理。
        String token = UUID.randomUUID().toString();
        try {
            List<Object> results = pipelineLayoutLocks(keys, token, true);
            if (results.size() != keys.size() || !results.stream().allMatch(Long.valueOf(1)::equals)) {
                throw new IllegalStateException(message);
            }
            return () -> releaseLayoutLocks(keys, token);
        } catch (RuntimeException e) {
            releaseLayoutLocks(keys, token);
            throw e;
        }
    }

    private List<Object> pipelineLayoutLocks(List<String> keys, String token, boolean acquire) {
        String script = acquire
                ? "if redis.call('set',KEYS[1],ARGV[1],'NX','EX',ARGV[2]) then return 1 else return 0 end"
                : "if redis.call('get',KEYS[1]) == ARGV[1] then return redis.call('del',KEYS[1]) else return 0 end";
        byte[] lua = script.getBytes(StandardCharsets.UTF_8);
        byte[] owner = token.getBytes(StandardCharsets.UTF_8);
        byte[] ttl = Long.toString(TimeUnit.MINUTES.toSeconds(TYPESETTING_OPERATION_LOCK_EXPIRE_MINUTES))
                .getBytes(StandardCharsets.UTF_8);
        return redisTemplate.executePipelined((RedisCallback<Object>) connection -> {
            for (String key : keys) {
                connection.scriptingCommands().eval(lua, ReturnType.INTEGER, 1,
                        key.getBytes(StandardCharsets.UTF_8), owner, ttl);
            }
            return null;
        });
    }

    private void releaseLayoutLocks(List<String> keys, String token) {
        try {
            pipelineLayoutLocks(keys, token, false);
        } catch (RuntimeException e) {
            log.warn("批量释放排版来源锁失败，逐条按令牌释放，count={}", keys.size(), e);
            releaseOperationLocks(keys, token);
        }
    }

    private ToLayoutPreparation prepareToLayout(LayoutConfirmRequest request, GraphicsWorkflow reserved) {
        validateToLayoutShape(request);
        List<ProductionPiece> productionPieces = new ArrayList<>();
        Map<String, Integer> productionPieceTotalQuantities = new LinkedHashMap<>();
        List<TypesettingInfo> typesettingInfos = new ArrayList<>();
        List<TypesettingProductionPieceVO> typesettingCells = request.getTypesettingCells();
        Set<String> partIds = new LinkedHashSet<>();
        Set<String> plateIds = new LinkedHashSet<>();
        for (TypesettingProductionPieceVO cell : typesettingCells) {
            if (TypesettingSourceType.PART.getCode().equals(cell.getSourceType())) partIds.add(cell.getSourceId());
            else plateIds.add(cell.getSourceId());
        }
        long loadStart = System.nanoTime();
        Map<String, ProductionPiece> piecesById = layoutPieceSnapshots.load(reserved, partIds);
        Map<String, TypesettingInfo> platesById = domainTypesettingService.findLayoutSources(plateIds);
        log.info("toLayout step=loadSources taskId={} parts={} plates={} elapsedMs={}",
                reserved == null ? null : reserved.id(), partIds.size(), plateIds.size(), elapsedMs(loadStart));

        // 按请求顺序组装，重复来源的各行保留独立数量，不能覆盖数据库原始总数。
        for (TypesettingProductionPieceVO cell : typesettingCells) {
            if (TypesettingSourceType.PART.getCode().equals(cell.getSourceType())) {
                ProductionPiece dbPiece = piecesById.get(cell.getSourceId());
                Integer quantity = cell.getQuantity();
                if (dbPiece == null) {
                    throw new IllegalArgumentException("生产工件不存在：" + cell.getSourceId());
                }
                if (!Objects.equals(request.getManufacturerMetaId(), dbPiece.getManufacturerId())) throw new IllegalArgumentException("不能排版其他工厂的生产工件");
                productionPieceTotalQuantities.putIfAbsent(dbPiece.getId(),
                        dbPiece.getQuantity() == null ? 0 : dbPiece.getQuantity());
                ProductionPiece selected = new ProductionPiece();
                BeanUtils.copyProperties(dbPiece, selected);
                selected.setQuantity(quantity);
                cell.setOrderItemId(dbPiece.getOrderItemId());
                cell.setIsRedo(dbPiece.getIsRedo());
                cell.setHaveBlood(isBloodPieceByCoordinates(dbPiece));
                productionPieces.add(selected);
            } else if (TypesettingSourceType.TYPESETTING.getCode().equals(cell.getSourceType())) {
                TypesettingInfo dbTypesettingInfo = platesById.get(cell.getSourceId());
                if (dbTypesettingInfo == null) {
                    throw new IllegalArgumentException("排版信息不存在：" + cell.getSourceId());
                }
                if (!Objects.equals(request.getManufacturerMetaId(), dbTypesettingInfo.getManufacturerMetaId())) throw new IllegalArgumentException("不能排版其他工厂的印版");
                if (Boolean.TRUE.equals(dbTypesettingInfo.getNestingFailed())) {
                    throw new IllegalArgumentException("排版失败，请先释放印版：" + cell.getSourceId());
                }
                if (TypesettingStatus.isLayoutInProgress(dbTypesettingInfo.getStatus())) {
                    throw new IllegalArgumentException("印版正在排版，暂不能用于排版：" + dbTypesettingInfo.getId());
                }
                if (TypesettingStatus.isFormeInProgress(dbTypesettingInfo.getStatus())) {
                    throw new IllegalArgumentException("印版正在确认或下发，暂不能用于排版：" + dbTypesettingInfo.getId());
                }
                if (dbTypesettingInfo instanceof TypesettingResultInfo
                        && !TypesettingStatus.PENDING.getCode().equals(dbTypesettingInfo.getStatus())) {
                    throw new IllegalArgumentException("只有已生成且可用的印版才能参与排版：" + cell.getSourceId());
                }
                TypesettingInfo selected = dbTypesettingInfo instanceof TypesettingResultInfo
                        ? new TypesettingResultInfo() : new TypesettingInfo();
                BeanUtils.copyProperties(dbTypesettingInfo, selected);
                selected.setQuantity(cell.getQuantity());
                cell.setHaveBlood(selected.getHaveBlood());
                typesettingInfos.add(selected);
            }
        }

        remainingPlateQuantities(typesettingInfos);

        if (sublimationLayoutValidationEnabled) {
            String sublimationResult = validateSublimationLayout(productionPieces, typesettingInfos, request.getLayoutMode());
            if (!"PASS".equals(sublimationResult)) {
                throw new IllegalArgumentException(sublimationResult);
            }
        }

        if (TypesettingLayoutMode.fromCode(request.getLayoutMode()) == TypesettingLayoutMode.NORMALIZED_SHAPED_TYPESETTING) {
            validateNormalizedMirrorImages(productionPieces);
        } else {
            requireSuccessfulLayoutValidation(validateDoubleSideMountingConsistency(productionPieces, typesettingInfos));
        }

        if (reserved == null) {
            for (ProductionPiece piece : productionPieces) {
                if (getPendingTypesettingQuantity(piece) < piece.getQuantity()) {
                    throw new IllegalArgumentException(piece.getProductionPieceId() + "可排版数量不足");
                }
            }
            long checkStart = System.nanoTime();
            String error = validateExistingProductionPieceReservations(productionPieces, productionPieceTotalQuantities);
            log.info("toLayout step=checkReservations count={} elapsedMs={}", partIds.size(), elapsedMs(checkStart));
            if (error != null) throw new IllegalArgumentException(error);
        } else {
            // 已在受理时扣减。核对本工作流的原子占用凭据，不能再次按剩余量校验或重复扣减。
            Map<String, Integer> expected = requestedPieceQuantities(request);
            for (ProductionPiece piece : productionPieces) {
                Integer count = expected.get(piece.getId());
                if (piece.getLayoutReservations() == null
                        || !count.equals(piece.getLayoutReservations().get(reserved.id()))
                        || getProcedureNodeQuantity(piece, "NODE_TYPESETTING_IN_PROGRESS", "排版中") < count) {
                    throw new IllegalStateException("排版占用已变化：" + piece.getProductionPieceId());
                }
            }
        }

        String filmConsistencyResult = validateFilmConsistency(productionPieces, typesettingInfos);
        if (!filmConsistencyResult.equals("PASS")) {
            throw new IllegalArgumentException(filmConsistencyResult);
        }
        // 步骤备注1：聚合本次确认印版是否含血位特征（零件当前/历史 + 来源印版haveBlood）
        boolean haveBlood = productionPieces.stream().anyMatch(this::isBloodPieceByCoordinates)
                || typesettingInfos.stream().anyMatch(info -> info != null && Boolean.TRUE.equals(info.getHaveBlood()));
        boolean isUrgent = productionPieces.stream().anyMatch(piece -> piece != null && Boolean.TRUE.equals(piece.getIsUrgent()))
                || typesettingInfos.stream().anyMatch(info -> info != null && Boolean.TRUE.equals(info.getIsUrgent()));

        ProcedureFlow commonProcedureFlow;
        try {
            commonProcedureFlow = validateAndBuildCommonProcedureFlow(productionPieces, typesettingInfos);
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException(ex.getMessage());
        }

        // 3. 校验材料是否一致
        String validateMaterialResult = validateMaterials(productionPieces);
        if (!validateMaterialResult.equals("PASS")) {
            throw new IllegalArgumentException(validateMaterialResult);
        }

        // 4. 校验特殊工艺的材料一致性
        String validateProcedureResult = validateSpecialProcedureMaterials(productionPieces);
        if (!validateProcedureResult.equals("PASS")) {
            throw new IllegalArgumentException(validateProcedureResult);
        }
        try {
            applyToLayoutContainerWidthInset(request, productionPieces, typesettingInfos);
            validateCellSizeAgainstContainers(request, productionPieces, typesettingInfos, TypesettingLayoutMode.fromCode(request.getLayoutMode()));
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException(ex.getMessage());
        }
        return new ToLayoutPreparation(productionPieces, typesettingInfos,
                typesettingCells, haveBlood, isUrgent, commonProcedureFlow);
    }

    public record ToLayoutPreparation(List<ProductionPiece> pieces,
            List<TypesettingInfo> layouts, List<TypesettingProductionPieceVO> cells,
            boolean haveBlood, boolean urgent, ProcedureFlow flow) { }

    /** Read-only admission check. Never reserve quantities, cache requests, render or call algorithms here. */
    public ToLayoutPreparation validateToLayoutRequest(LayoutConfirmRequest request) {
        if (request == null) throw new IllegalArgumentException("排版参数不能为空");
        return prepareToLayout(preflightCopy(request, LayoutConfirmRequest.class), null);
    }

    private <T> T preflightCopy(T value, Class<T> type) {
        return JSON.parseObject(JSON.toJSONString(value, com.alibaba.fastjson2.JSONWriter.Feature.FieldBased),
                type, com.alibaba.fastjson2.JSONReader.Feature.FieldBased);
    }

    private void validateToLayoutShape(LayoutConfirmRequest request) {
        if (request == null || StringUtils.isBlank(request.getManufacturerMetaId())) throw new IllegalArgumentException("工厂ID不能为空");
        if (StringUtils.isBlank(request.getLayoutMode())) throw new IllegalArgumentException("排版方式不能为空");
        TypesettingLayoutMode.fromCode(request.getLayoutMode());
        if (CollectionUtils.isEmpty(request.getTypesettingCells())) throw new IllegalArgumentException("至少选择一个有效排版来源");
        for (TypesettingProductionPieceVO cell : request.getTypesettingCells()) {
            if (cell == null || StringUtils.isBlank(cell.getSourceId()) || cell.getQuantity() == null || cell.getQuantity() <= 0
                    || !(TypesettingSourceType.PART.getCode().equals(cell.getSourceType()) || TypesettingSourceType.TYPESETTING.getCode().equals(cell.getSourceType()))) {
                throw new IllegalArgumentException("排版来源类型、ID及正数数量不能为空");
            }
        }
        if (request.getContainers() != null) for (var container : request.getContainers()) {
            if (container == null || container.getWidth() == null || container.getHeight() == null || container.getWidth() <= 0 || container.getHeight() <= 0) throw new IllegalArgumentException("容器宽高必须为正数");
        }
    }

    public String allocateLayoutId(String factory, String workflowId, boolean resultLayout) {
        return resultLayout ? resultLayoutId(workflowId) : generateTypesettingId(factory);
    }

    private Map<String, Integer> requestedPieceQuantities(LayoutConfirmRequest request) {
        return request.getTypesettingCells().stream()
                .filter(cell -> TypesettingSourceType.PART.getCode().equals(cell.getSourceType()))
                .collect(Collectors.toMap(TypesettingProductionPieceVO::getSourceId,
                        TypesettingProductionPieceVO::getQuantity, Math::addExact, LinkedHashMap::new));
    }

    /** 先占用并保存排版记录，再允许后台领取。保留工作流原始入参，避免重复扣减容器内缩。 */
    public void reserveLayout(GraphicsWorkflow job, ToLayoutPreparation prepared) {
        LayoutConfirmRequest request = JSON.parseObject(job.payload(), LayoutConfirmRequest.class);
        TypesettingInfo info = "RESULT_TO_LAYOUT".equals(job.kind()) ? new TypesettingResultInfo() : new TypesettingInfo();
        initializeTypesettingInfo(request, prepared, job.layoutId(), info);
        info.setStatus(TypesettingStatus.LAYOUT_PROCESSING.getCode());
        info.setTypesettingCells(toSourceCells(prepared.cells()).stream()
                .filter(cell -> TypesettingSourceType.PART.getCode().equals(cell.getSourceType())).toList());
        productionPieceService.reserveLayoutPieces(job.id(), requestedPieceQuantities(request));
        domainTypesettingService.addTypesetting(info);
        layoutPieceSnapshots.save(job, prepared.pieces());
    }

    private static long elapsedMs(long start) {
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
    }

    private List<TypesettingInfo> layoutRecords(GraphicsWorkflow job) {
        return domainTypesettingService.findByExactTypesettingIdFromPrimary(job.layoutId()).stream()
                .filter(info -> job.layoutId().equals(info.getTypesettingId()))
                .filter(info -> job.manufacturerMetaId().equals(info.getManufacturerMetaId()))
                .toList();
    }

    /** 已进入交接，保留排版记录和工艺数量，仅清理不再允许自动回退的临时凭据。 */
    public void clearLayoutReceipts(GraphicsWorkflow job) {
        layoutPieceSnapshots.clear(job);
        LayoutConfirmRequest request = JSON.parseObject(job.payload(), LayoutConfirmRequest.class);
        productionPieceService.commitLayoutPieces(job.id(), requestedPieceQuantities(request).keySet());
    }

    public void rollbackLayout(GraphicsWorkflow job, String reason) {
        // 回调可能先于提交响应。与回调、客户释放串行判断，已有终态时绝不自动退量。
        List<String> keys = List.of(buildNestingCallbackLockKey(job.layoutId()));
        String token = acquireOperationLocks(keys, "印版回调或释放正在处理，稍后重试回退");
        try {
            var records = layoutRecords(job);
            boolean alreadyReleased = records.isEmpty() && (job.submitting() || "RUNNING".equals(job.status()));
            if (alreadyReleased || records.stream().anyMatch(info -> Boolean.TRUE.equals(info.getNestingFailed())
                    || (!TypesettingStatus.LAYOUT_PROCESSING.getCode().equals(info.getStatus())
                    && !TypesettingStatus.IN_PROGRESS.getCode().equals(info.getStatus())))) {
                clearLayoutReceipts(job);
                return;
            }
            layoutPieceSnapshots.clear(job);
            LayoutConfirmRequest request = JSON.parseObject(job.payload(), LayoutConfirmRequest.class);
            productionPieceService.releaseLayoutPieces(job.id(), requestedPieceQuantities(request));
            for (TypesettingInfo info : records) {
                info.setStatus(TypesettingStatus.FAILED.getCode());
                info.setRemark(reason);
                info.setTypesettingCells(List.of());
                domainTypesettingService.updateTypesetting(info);
            }
        } finally {
            releaseOperationLocks(keys, token);
        }
    }

    public LayoutConfirmResult executeReservedLayout(GraphicsWorkflow job) {
        long start = System.nanoTime();
        try {
            LayoutConfirmRequest request = JSON.parseObject(job.payload(), LayoutConfirmRequest.class);
            try (var ignored = lockLayoutSources(request)) {
                log.info("toLayout step=workerLock taskId={} layoutId={} elapsedMs={}",
                        job.id(), job.layoutId(), elapsedMs(start));
                TypesettingInfo info = layoutRecords(job).stream()
                        .filter(row -> TypesettingStatus.LAYOUT_PROCESSING.getCode().equals(row.getStatus()))
                        .findFirst().orElse(null);
                if (info == null) throw new IllegalStateException("排版占用记录不存在或已失效：" + job.layoutId());
                return doToLayout(request, info, job);
            }
        } finally {
            layoutPieceSnapshots.clear(job);
            log.info("toLayout step=workerTotal taskId={} layoutId={} elapsedMs={}",
                    job.id(), job.layoutId(), elapsedMs(start));
        }
    }

    private LayoutConfirmResult doToLayout(LayoutConfirmRequest request, TypesettingInfo typesettingInfo) {
        // 兼容升级前已排队、尚未在入口占用的任务。
        return doToLayout(request, typesettingInfo, null);
    }

    private LayoutConfirmResult doToLayout(LayoutConfirmRequest request, TypesettingInfo typesettingInfo,
                                            GraphicsWorkflow reserved) {
        long start = System.nanoTime();
        ToLayoutPreparation prepared = prepareToLayout(request, reserved);
        String cacheKey = reserved != null ? reserved.layoutId() : typesettingInfo instanceof TypesettingResultInfo
                ? generateTypesettingResultId() : generateTypesettingId(request.getManufacturerMetaId());
        try {
            String requestJson = JSON.toJSONString(request);
            redisTemplate.opsForValue().set(cacheKey, requestJson, CACHE_EXPIRE_HOURS, TimeUnit.HOURS);
        } catch (Exception e) {
            return LayoutConfirmResult.failed("缓存请求数据失败：" + e.getMessage());
        }
        TypesettingLayoutMode layoutMode = TypesettingLayoutMode.fromCode(request.getLayoutMode());
        initializeTypesettingInfo(request, prepared, cacheKey, typesettingInfo);
        log.info("toLayout step=prepare layoutId={} elapsedMs={}", cacheKey, elapsedMs(start));
        List<TypesettingSourceCell> sourceCells = toSourceCells(prepared.cells());
        Map<String, Integer> reservedPieces = new LinkedHashMap<>();
        NestingRequest nestingRequest;
        try {
            if (reserved == null) reserveToLayoutPieces(prepared.pieces(), cacheKey, reservedPieces);
            typesettingInfo.setTypesettingCells(sourceCells.stream()
                    .filter(cell -> TypesettingSourceType.PART.getCode().equals(cell.getSourceType()))
                    .toList());
            long buildStart = System.nanoTime();
            nestingRequest = reserved != null ? buildNestingRequest(request, cacheKey, typesettingInfo, prepared)
                    : RemoteGraphics.beforeFirstTask(() -> {
                typesettingInfo.setStatus(TypesettingStatus.LAYOUT_PROCESSING.getCode());
                TypesettingInfo saved = domainTypesettingService.addTypesetting(typesettingInfo);
                typesettingInfo.setId(saved.getId());
                typesettingInfo.setCreateTime(saved.getCreateTime());
            }, () -> buildNestingRequest(request, cacheKey, typesettingInfo, prepared));
            log.info("toLayout step=buildNestingRequest layoutId={} elapsedMs={}", cacheKey, elapsedMs(buildStart));

            if (layoutMode == TypesettingLayoutMode.NORMALIZED_SHAPED_TYPESETTING) {
                Set<String> mirrored = nestingRequest.getNestManifest().getElements().stream()
                        .filter(e -> !CollectionUtils.isEmpty(e.getMirrorConfig()))
                        .map(e -> StringUtils.removeStart(e.getId(), MARKED_NESTING_PREFIX))
                        .collect(Collectors.toSet());
                sourceCells.forEach(cell -> cell.setMirrorRequired(mirrored.contains(cell.getSourceId())));
            }
            LinkedHashMap<String, String> mergedMarks = new LinkedHashMap<>();
            mergeSourceProductionPieceMarks(prepared.pieces(), mergedMarks);
            mergeSourceTypesettingMarks(prepared.layouts(), mergedMarks);
            mergeMarkMapIncrementally(CaifuSeparatorMarkers.collect(nestingRequest), mergedMarks, "marker");
            if (!mergedMarks.isEmpty()) {
                typesettingInfo.setMarks(mergedMarks);
            }
            if (reserved != null) {
                graphicsWorkflowService.beginLayoutSubmission(reserved.id());
            }
            reserveToLayoutPlates(prepared.layouts());
        } catch (Exception e) {
            if (reserved != null) return LayoutConfirmResult.failed(resolveExceptionMessage(e));
            return failToLayoutPreparation(typesettingInfo, sourceCells, reservedPieces, e);
        }
        typesettingInfo.setTypesettingCells(sourceCells);
        try {
            persistAndSubmitTypesetting(typesettingInfo, nestingRequest, layoutMode);
        } catch (AlgorithmCoreApiService.LayoutSubmissionRejected ex) {
            if (reserved == null || !prepared.layouts().isEmpty()) {
                // 来源印版也已扣减时保留完整现场，供核对后统一释放。
                throw new IllegalStateException(ex.getMessage(), ex);
            }
            throw ex;
        }
        if (reserved != null) {
            // 仅真实接单后记录，调用前保存的请求日志不能作为接单凭据。
            graphicsWorkflowService.recordLayoutAcceptance(reserved.id());
            productionPieceService.commitLayoutPieces(reserved.id(), requestedPieceQuantities(request).keySet());
        }

        LayoutConfirmResult result = new LayoutConfirmResult();
        result.setSuccess(true);
        result.setLayoutId(cacheKey);
        result.setStatus("SUBMITTED");
        result.setMessage("排版算法已受理，等待算法回调");
        return result;
    }

    private void reserveToLayoutPieces(List<ProductionPiece> pieces, String typesettingId,
                                       Map<String, Integer> reservedPieces) {
        Map<String, Integer> pieceReservations = pieces.stream()
                .collect(Collectors.toMap(ProductionPiece::getId, ProductionPiece::getQuantity,
                        Integer::sum, LinkedHashMap::new));
        // MongoDB 单文档原子划转。逐个确认成功的零件，后续失败时可精确回退。
        for (Map.Entry<String, Integer> entry : pieceReservations.entrySet()) {
            long matched = productionPieceService.reservePendingTypesettingQuantities(
                    Map.of(entry.getKey(), entry.getValue()));
            if (matched != 1) {
                throw new IllegalStateException("生产工件 " + entry.getKey() + " 待排版数量不足或节点已变化");
            }
            reservedPieces.put(entry.getKey(), entry.getValue());
        }
        log.info("toLayout零件占用成功, typesettingId={}, expected={}, matched={}, reservations={}",
                typesettingId, pieceReservations.size(), reservedPieces.size(), reservedPieces);
    }

    private LayoutConfirmResult failToLayoutPreparation(TypesettingInfo layout, List<TypesettingSourceCell> sourceCells,
                                                        Map<String, Integer> reservedPieces, Exception cause) {
        Iterator<Map.Entry<String, Integer>> reservations = reservedPieces.entrySet().iterator();
        while (reservations.hasNext()) {
            Map.Entry<String, Integer> entry = reservations.next();
            try {
                productionPieceService.transferPieceQuantitiesBetweenNodesStrict(List.of(
                        new PieceQuantityTransfer(entry.getKey(), "NODE_TYPESETTING_IN_PROGRESS",
                                "NODE_TYPESETTING", entry.getValue())));
                reservations.remove();
            } catch (RuntimeException e) {
                log.error("排版准备失败后回退零件数量失败, typesettingId={}, pieceId={}",
                        layout.getTypesettingId(), entry.getKey(), e);
            }
        }
        String reason = resolveExceptionMessage(cause);
        if (!reservedPieces.isEmpty()) {
            reason += "；部分零件数量未回退，请释放失败的排版记录";
        }
        if (layout.getId() != null || !reservedPieces.isEmpty()) {
            layout.setTypesettingCells(sourceCells.stream()
                    .filter(cell -> TypesettingSourceType.PART.getCode().equals(cell.getSourceType()))
                    .filter(cell -> reservedPieces.containsKey(cell.getSourceId()))
                    .toList());
            layout.setStatus(TypesettingStatus.FAILED.getCode());
            layout.setRemark(reason);
            if (layout.getId() == null) {
                domainTypesettingService.addTypesetting(layout);
            } else {
                domainTypesettingService.updateTypesetting(layout);
            }
        }
        return LayoutConfirmResult.failed(reason);
    }

    // 算法保留每行数量，同一来源印版的剩余量累计校验、仅写回一次。
    private Map<String, Integer> remainingPlateQuantities(List<TypesettingInfo> layouts) {
        Map<String, Integer> remaining = new HashMap<>();
        for (TypesettingInfo info : layouts) {
            Integer quantity = info.getQuantity();
            if (quantity == null || quantity <= 0) continue;
            int available = remaining.getOrDefault(info.getId(), info.getLeaveQuantity() == null ? 0 : info.getLeaveQuantity());
            if (quantity > available) {
                throw new IllegalArgumentException(info.getId() + "排版数量超出");
            }
            remaining.put(info.getId(), available - quantity);
        }
        return remaining;
    }

    private void reserveToLayoutPlates(List<TypesettingInfo> layouts) {
        Map<String, Integer> remaining = remainingPlateQuantities(layouts);
        for (TypesettingInfo info : layouts) {
            Integer quantity = remaining.remove(info.getId());
            if (quantity == null) continue;
            info.setLeaveQuantity(quantity);
            domainTypesettingService.updateTypesetting(info);
        }
    }

    private void initializeTypesettingInfo(LayoutConfirmRequest request, ToLayoutPreparation prepared,
                                                  String typesettingId, TypesettingInfo typesettingInfo) {
        List<ProductionPiece> productionPieces = prepared.pieces();
        List<TypesettingInfo> typesettingInfos = prepared.layouts();
        ProcedureFlow commonProcedureFlow = prepared.flow();
        typesettingInfo.setTypesettingId(typesettingId);
        if (typesettingInfo instanceof TypesettingResultInfo resultInfo) {
            resultInfo.setOrderId(request.getOrderId());
        }
        List<String> materialConfigs = productionPieces.stream()
                .map(ProductionPiece::getMaterialConfig)
                .filter(Objects::nonNull)
                .map(MaterialConfig::getMaterialId)
                .filter(StringUtils::isNotBlank)
                .distinct()
                .collect(Collectors.toList());
        MaterialConfig unifiedMaterialConfig = productionPieces.stream()
                .map(ProductionPiece::getMaterialConfig)
                .filter(Objects::nonNull)
                .findFirst()
                .orElseGet(() -> typesettingInfos.stream()
                        .map(TypesettingInfo::getMaterialConfig)
                        .filter(Objects::nonNull)
                        .findFirst()
                        .orElse(null));
        String commonProcessingFlow = resolveProcessingFlowFromOrderItem(productionPieces, typesettingInfos);
        commonProcessingFlow = appendDoubleSideProcessingFlow(commonProcessingFlow, productionPieces, typesettingInfos, commonProcedureFlow);
        if (materialConfigs.isEmpty() && unifiedMaterialConfig != null && StringUtils.isNotBlank(unifiedMaterialConfig.getMaterialId())) {
            materialConfigs = Collections.singletonList(unifiedMaterialConfig.getMaterialId());
        }
        typesettingInfo.setMaterialConfig(unifiedMaterialConfig);
        typesettingInfo.setMaterialConfigs(materialConfigs);
        typesettingInfo.setProcessingFlow(commonProcessingFlow);
        typesettingInfo.setProcedureFlow(commonProcedureFlow);
        typesettingInfo.setManufacturerMetaId(request.getManufacturerMetaId());
        typesettingInfo.setQuantity(1);
        typesettingInfo.setLeaveQuantity(1);
        typesettingInfo.setIsUrgent(prepared.urgent());
        typesettingInfo.setHaveBlood(prepared.haveBlood());
        typesettingInfo.setLayoutMode(request.getLayoutMode());
    }

    void persistAndSubmitTypesetting(TypesettingInfo typesettingInfo,
                                     NestingRequest nestingRequest,
                                     TypesettingLayoutMode layoutMode) {
        // 排版回调可能早于提交返回，先落库状态和来源明细。
        long persistStart = System.nanoTime();
        typesettingInfo.setStatus(TypesettingStatus.IN_PROGRESS.getCode());
        if (typesettingInfo.getId() == null) {
            domainTypesettingService.addTypesetting(typesettingInfo);
        } else {
            domainTypesettingService.updateTypesetting(typesettingInfo);
        }
        log.info("toLayout step=persist layoutId={} elapsedMs={}", typesettingInfo.getTypesettingId(), elapsedMs(persistStart));
        switch (layoutMode.getLayoutCategory()) {
            case "grid_typesetting":
                algorithmCoreApiService.generateGridNestedFilesAsync(nestingRequest);
                break;
            case "vertical_typesetting":
                algorithmCoreApiService.generateVerticalNestedFilesAsync(nestingRequest);
                break;
            case "rect_typesetting":
                algorithmCoreApiService.generateRectNestedFilesAsync(nestingRequest);
                break;
            default:
                algorithmCoreApiService.generateNestedFilesAsync(nestingRequest);
                break;
        }
    }

    /**
     * Production-piece node quantities are operational state and can be overwritten by legacy
     * full-document updates.  A non-deleted layout record is the durable reservation ledger, so
     * include its source-cell quantities when deciding whether another layout may be created.
     */
    String validateExistingProductionPieceReservations(List<ProductionPiece> requestedPieces,
                                                       Map<String, Integer> totalQuantities) {
        if (CollectionUtils.isEmpty(requestedPieces)) {
            return null;
        }
        Set<String> sourceIds = requestedPieces.stream().map(ProductionPiece::getId)
                .filter(StringUtils::isNotBlank).collect(Collectors.toSet());
        Map<String, Integer> reservedQuantities = new HashMap<>();
        Map<String, Set<String>> reservationLayoutIds = new HashMap<>();
        for (TypesettingInfo layout : domainTypesettingService.findByProductionPieceSourceIds(sourceIds)) {
            // 镜像版与正面共用零件，和打印、释放排版一样只统计正面的占用。
            if (layout == null || isMirrorTypesettingInfo(layout)
                    || CollectionUtils.isEmpty(layout.getTypesettingCells())) {
                continue;
            }
            for (TypesettingSourceCell cell : layout.getTypesettingCells()) {
                if (cell != null && TypesettingSourceType.PART.getCode().equals(cell.getSourceType())
                        && sourceIds.contains(cell.getSourceId())) {
                    int quantity = cell.getQuantity() == null || cell.getQuantity() <= 0 ? 1 : cell.getQuantity();
                    reservedQuantities.merge(cell.getSourceId(), quantity, Integer::sum);
                    if (StringUtils.isNotBlank(layout.getTypesettingId())) {
                        reservationLayoutIds.computeIfAbsent(cell.getSourceId(), ignored -> new LinkedHashSet<>())
                                .add(layout.getTypesettingId());
                    }
                }
            }
        }
        Map<String, Integer> requestedQuantities = requestedPieces.stream()
                .filter(piece -> piece != null && StringUtils.isNotBlank(piece.getId()))
                .collect(Collectors.toMap(ProductionPiece::getId,
                        piece -> piece.getQuantity() == null ? 0 : piece.getQuantity(), Integer::sum));
        Map<String, String> businessIds = requestedPieces.stream()
                .filter(piece -> piece != null && StringUtils.isNotBlank(piece.getId()))
                .collect(Collectors.toMap(ProductionPiece::getId, ProductionPiece::getProductionPieceId,
                        (left, right) -> left));
        for (Map.Entry<String, Integer> request : requestedQuantities.entrySet()) {
            int requested = request.getValue();
            int total = totalQuantities.getOrDefault(request.getKey(), 0);
            int reserved = reservedQuantities.getOrDefault(request.getKey(), 0);
            if (reserved + requested > total) {
                ProductionPiece piece = requestedPieces.stream()
                        .filter(candidate -> request.getKey().equals(candidate.getId()))
                        .findFirst().orElse(null);
                int pendingNodeQuantity = getProcedureNodeQuantity(piece, "NODE_TYPESETTING", "待排版");
                int inProgressNodeQuantity = getProcedureNodeQuantity(
                        piece, "NODE_TYPESETTING_IN_PROGRESS", "排版中");
                log.warn("检测到生产零件重复排版或节点数量不一致, pieceId={}, productionPieceId={}, "
                                + "total={}, requested={}, layoutReserved={}, pendingNode={}, inProgressNode={}, layouts={}",
                        request.getKey(), businessIds.get(request.getKey()), total, requested, reserved,
                        pendingNodeQuantity, inProgressNodeQuantity,
                        reservationLayoutIds.getOrDefault(request.getKey(), Collections.emptySet()));
                return businessIds.get(request.getKey()) + "已被排版文件占用，可用数量="
                        + Math.max(total - reserved, 0) + "，占用排版="
                        + reservationLayoutIds.getOrDefault(request.getKey(), Collections.emptySet());
            }
        }
        return null;
    }

    private int getProcedureNodeQuantity(ProductionPiece piece, String nodeId, String nodeName) {
        if (piece == null || piece.getProcedureFlow() == null
                || CollectionUtils.isEmpty(piece.getProcedureFlow().getNodes())) {
            return 0;
        }
        return piece.getProcedureFlow().getNodes().stream()
                .filter(Objects::nonNull)
                .filter(node -> nodeId.equals(node.getNodeId()) || nodeName.equals(node.getNodeName()))
                .map(ProcedureFlowNode::getPieceQuantity)
                .filter(Objects::nonNull)
                .findFirst().orElse(0);
    }

    /** Prevents layout while any item in one of the selected pieces' orders is still being generated. */
    private void ensureProductionPiecesGenerated(List<ProductionPiece> productionPieces) {
        Set<String> orderItemIds = productionPieces.stream()
                .map(ProductionPiece::getOrderItemId)
                .filter(StringUtils::isNotBlank)
                .collect(Collectors.toSet());
        if (orderItemIds.isEmpty()) {
            return;
        }
        Map<String, OrderItem> orderItems = orderItemService.findByOrderItemIds(orderItemIds).stream()
                .collect(Collectors.toMap(OrderItem::getOrderItemId, item -> item, (left, right) -> left));
        Set<String> orderIds = orderItems.values().stream()
                .map(OrderItem::getOrderId)
                .filter(StringUtils::isNotBlank)
                .collect(Collectors.toSet());
        List<ProductionPieceGenerationTask> tasks = productionPieceGenerationTaskService.findByOrderIds(orderIds);
        Set<String> pendingItemIds = tasks.stream()
                .filter(task -> task.getOrderItemIdList() != null)
                .flatMap(task -> task.getOrderItemIdList().stream())
                .filter(StringUtils::isNotBlank)
                .collect(Collectors.toSet());
        if (pendingItemIds.isEmpty()) {
            return;
        }
        Map<String, OrderItem> pendingItems = orderItemService.findByOrderItemIds(pendingItemIds).stream()
                .collect(Collectors.toMap(OrderItem::getOrderItemId, item -> item, (left, right) -> left));
        for (ProductionPieceGenerationTask task : tasks) {
            if (task.getOrderItemIdList() == null) {
                continue;
            }
            for (String pendingItemId : task.getOrderItemIdList()) {
                OrderItem pendingItem = pendingItems.get(pendingItemId);
                // 兼容转单前遗留的任务：已删除或已转出该订单的订单项不再阻塞排版。
                if (pendingItem != null && Objects.equals(task.getOrderId(), pendingItem.getOrderId())) {
                    throw new IllegalStateException("订单" + task.getOrderId() + "-订单项"
                            + pendingItemId + "的生产零件未完全生成，请稍后排版");
                }
            }
        }
    }


    private void mergeSourceProductionPieceMarks(List<ProductionPiece> productionPieces, LinkedHashMap<String, String> target) {
        if (productionPieces == null || target == null) {
            return;
        }
        for (ProductionPiece piece : productionPieces) {
            if (piece == null || piece.getMarks() == null || piece.getMarks().isEmpty()) {
                continue;
            }
            mergeMarkMapIncrementally(piece.getMarks(), target, resolveProductionPieceMarkSourceKey(piece));
        }
    }

    private void mergeSourceTypesettingMarks(List<TypesettingInfo> typesettingInfos, LinkedHashMap<String, String> target) {
        if (typesettingInfos == null || target == null) {
            return;
        }
        for (TypesettingInfo info : typesettingInfos) {
            if (info == null || info.getMarks() == null || info.getMarks().isEmpty()) {
                continue;
            }
            mergeMarkMapIncrementally(info.getMarks(), target, resolveTypesettingMarkSourceKey(info));
        }
    }

    private void mergeMarkMapIncrementally(Map<String, String> sourceMarks, LinkedHashMap<String, String> target, String sourceKey) {
        if (sourceMarks == null || sourceMarks.isEmpty() || target == null) {
            return;
        }
        for (Map.Entry<String, String> entry : sourceMarks.entrySet()) {
            if (entry == null || StringUtils.isBlank(entry.getValue())) {
                continue;
            }
            String baseKey = StringUtils.isNotBlank(entry.getKey()) ? entry.getKey() : ("sourceMark_" + target.size());
            target.put(resolveIncrementalMarkKey(target, baseKey, sourceKey), entry.getValue());
        }
    }

    private String resolveIncrementalMarkKey(LinkedHashMap<String, String> target, String baseKey, String sourceKey) {
        if (!target.containsKey(baseKey)) {
            return baseKey;
        }
        String sourcePrefix = StringUtils.isNotBlank(sourceKey) ? sourceKey : "source";
        String candidate = sourcePrefix + ":" + baseKey;
        int index = 1;
        while (target.containsKey(candidate)) {
            candidate = sourcePrefix + ":" + baseKey + "_" + index;
            index++;
        }
        return candidate;
    }

    private String resolveProductionPieceMarkSourceKey(ProductionPiece piece) {
        if (piece == null) {
            return "productionPiece";
        }
        if (StringUtils.isNotBlank(piece.getProductionPieceId())) {
            return piece.getProductionPieceId();
        }
        if (StringUtils.isNotBlank(piece.getId())) {
            return piece.getId();
        }
        return "productionPiece";
    }

    private String resolveTypesettingMarkSourceKey(TypesettingInfo info) {
        if (info == null) {
            return "typesetting";
        }
        if (StringUtils.isNotBlank(info.getTypesettingId())) {
            return info.getTypesettingId();
        }
        if (StringUtils.isNotBlank(info.getId())) {
            return info.getId();
        }
        return "typesetting";
    }

    /**
     * 确认排版主流程。
     *
     * <p>业务目标：把“待确认”的排版记录转换为一条可提交给算法服务的印版生成任务。
     * 当前关键步骤如下：
     * <ol>
     *   <li>参数校验：必须传入排版记录 ID；</li>
     *   <li>数据库读取：按 ID 查询最新 TypesettingInfo；</li>
     *   <li>业务校验：要求存在 nestedSvg；</li>
     *   <li>模式确定：优先使用本次请求 layoutMode，否则回退到数据库记录；</li>
     *   <li>模式派生：调用 applyLayoutModeConfig 回填 requireJson/requirePlt/anchor 等派生字段；</li>
     *   <li>构建 FormeGenerationRequest 并异步提交给算法服务。</li>
     * </ol>
     *
     * <p>说明：plt 二维码模式依赖 manufacturerMetaId 生成队列码与二维码。
     */
    public LayoutConfirmResult confirmLayout(TypesettingInfo request) {
        return confirmLayout(request, domainTypesettingService::findById);
    }

    public LayoutConfirmResult confirmResultLayout(String id, String layoutMode) {
        TypesettingInfo request = new TypesettingInfo();
        request.setId(id);
        request.setLayoutMode(layoutMode);
        return confirmLayout(request, typesettingResultService::findInfoById);
    }

    private LayoutConfirmResult confirmLayout(TypesettingInfo request, Function<String, TypesettingInfo> findLayout) {
        if (request == null || StringUtils.isBlank(request.getId())) {
            throw new IllegalArgumentException("确认排版参数不能为空，且必须包含排版ID");
        }
        TypesettingInfo lockInfo = findLayout.apply(request.getId());
        List<String> operationLockKeys = buildTypesettingOperationLockKeys(lockInfo, request.getId());
        String operationLockToken = acquireOperationLocks(operationLockKeys, "排版记录正在确认中，请勿重复确认");
        try {
            return doConfirmLayout(request, findLayout);
        } finally {
            releaseOperationLocks(operationLockKeys, operationLockToken);
        }
    }

    private LayoutConfirmResult doConfirmLayout(TypesettingInfo request, Function<String, TypesettingInfo> findLayout) {
        if (request == null || StringUtils.isBlank(request.getId())) {
            throw new IllegalArgumentException("确认排版参数不能为空，且必须包含排版ID");
        }
        TypesettingInfo typesettingInfo = findLayout.apply(request.getId());
        if (typesettingInfo == null) {
            throw new IllegalArgumentException("排版信息不存在：" + request.getId());
        }
        String workflowId = currentConfirmationWorkflowId();
        TypesettingInfo mirrorTypesettingInfo = null;
        boolean submitted = false;
        try {
            TypesettingLayoutMode layoutMode = validateConfirmation(typesettingInfo, request.getLayoutMode(), null, workflowId);
            beginConfirmation(typesettingInfo, TypesettingStatus.CONFIRM_IN_PROGRESS, workflowId);
            typesettingInfo.setLayoutMode(layoutMode.getCode());
            typesettingInfo.applyLayoutModeConfig();

            String businessId = resolveFormeBusinessId(typesettingInfo, layoutMode);
            FormeGenerationRequest formeRequest = buildConfirmFormeGenerationRequest(typesettingInfo, layoutMode, businessId);
            String formeOpRemark = "FORME_OP:LAYOUT";
            mirrorTypesettingInfo = resolveMirrorTypesettingInfo(typesettingInfo);
            FormeGenerationRequest mirrorFormeRequest = null;
            if (mirrorTypesettingInfo != null) {
                if (mirrorTypesettingInfo.getElement() != null && StringUtils.isNotBlank(mirrorTypesettingInfo.getElement().getNestedMirrorSvg())) {
                    mirrorTypesettingInfo.getElement().setNestedSvg(mirrorTypesettingInfo.getElement().getNestedMirrorSvg());
                }
                mirrorTypesettingInfo.setStatus(TypesettingStatus.CONFIRM_IN_PROGRESS.getCode());
                ensureMirrorTypesettingExists(mirrorTypesettingInfo, workflowId);
                mirrorFormeRequest = buildConfirmFormeGenerationRequest(
                        mirrorTypesettingInfo,
                        TypesettingLayoutMode.fromCode(mirrorTypesettingInfo.getLayoutMode()),
                        resolveMirrorFormeBusinessId(mirrorTypesettingInfo, businessId)
                );
            }

            submitConfirmationForme(typesettingInfo, formeRequest, formeOpRemark);
            submitted = true;
            if (mirrorFormeRequest != null) {
                submitConfirmationForme(mirrorTypesettingInfo, mirrorFormeRequest, formeOpRemark);
            }

            LayoutConfirmResult result = new LayoutConfirmResult();
            result.setSuccess(true);
            result.setMessage("确认排版任务已提交，等待回调");
            return result;
        } catch (TypesettingPreAlgorithmValidationException e) {
            if (!submitted) {
                restoreConfirmationAfterFailure(typesettingInfo, workflowId, e.getMessage());
            }
            restoreConfirmationAfterFailure(mirrorTypesettingInfo, workflowId, e.getMessage());
            return LayoutConfirmResult.failed(e.getMessage());
        } catch (Exception e) {
            String failureReason = "确认排版处理失败：" + resolveExceptionMessage(e);
            log.error(failureReason, e);
            if (!submitted) {
                restoreConfirmationAfterFailure(typesettingInfo, workflowId, failureReason);
            }
            restoreConfirmationAfterFailure(mirrorTypesettingInfo, workflowId, failureReason);
            return LayoutConfirmResult.failed(failureReason);
        }
    }

    public void validateResultLayoutConfirmation(TypesettingInfo request) {
        TypesettingInfo info = requireResultRecord(request.getId());
        validateConfirmationAdmission(info, request.getLayoutMode(), null);
    }

    public void validateResultPrintConfirmation(ConfirmPrintRequest request) {
        if (StringUtils.isBlank(request.getDeviceCode())) {
            throw new IllegalArgumentException("设备编号不能为空");
        }
        TypesettingInfo info = requireResultRecord(request.getId());
        if (TypesettingStatus.PENDING.getCode().equals(info.getStatus())) {
            validateGeneratedPlateDispatch(info, request);
        } else {
            validateConfirmationAdmission(info, request.getLayoutMode(), request.getDeviceCode());
        }
    }

    private TypesettingInfo requireResultRecord(String id) {
        if (StringUtils.isBlank(id)) {
            throw new IllegalArgumentException("排版ID不能为空");
        }
        TypesettingInfo info = typesettingResultService.findInfoById(id);
        if (info == null) {
            throw new IllegalArgumentException("排版结果不存在：" + id);
        }
        return info;
    }

    private void submitConfirmationForme(TypesettingInfo info, FormeGenerationRequest request, String operation) {
        // 持久化回调标记和构建器回填的资源后再提交，支持算法快速回调。
        info.setRemark(operation);
        mergeExistingMarksBeforeUpdate(info);
        domainTypesettingService.updateTypesetting(info);
        String requestJson = JSON.toJSONString(request);
        log.info("提交印版生成任务, recordId={}, operation={}, formeRequest={}", info.getId(), operation, requestJson);
        algorithmCoreApiService.generateFormeAsync(requestJson, request.getCallbackConfig().getCallbackUrl());
    }

    public void validateConfirmLayoutRequest(TypesettingInfo request) {
        TypesettingInfo info = requireConfirmationRecord(request == null ? null : request.getId());
        if (StringUtils.isNotBlank(request.getManufacturerMetaId()) && !Objects.equals(request.getManufacturerMetaId(), info.getManufacturerMetaId())) throw new IllegalArgumentException("不能确认其他工厂的印版");
        validateConfirmationAdmission(info, request.getLayoutMode(), null);
    }

    public void validateConfirmPrintRequest(ConfirmPrintRequest request) {
        if (request == null || StringUtils.isBlank(request.getDeviceCode())) throw new IllegalArgumentException("设备编号不能为空");
        validateConfirmationAdmission(requireConfirmationRecord(request.getId()), request.getLayoutMode(), request.getDeviceCode());
    }

    private TypesettingInfo requireConfirmationRecord(String id) {
        if (StringUtils.isBlank(id)) throw new IllegalArgumentException("排版ID不能为空");
        TypesettingInfo info = domainTypesettingService.findById(id);
        if (info == null) throw new IllegalArgumentException("排版信息不存在：" + id);
        return info;
    }

    private void validateConfirmationAdmission(TypesettingInfo info, String mode, String device) {
        try { validateConfirmation(info, mode, device, null); }
        catch (TypesettingPreAlgorithmValidationException e) { throw new IllegalArgumentException(e.getMessage(), e); }
    }

    private TypesettingLayoutMode validateConfirmation(TypesettingInfo info, String requestedMode, String device,
                                                        String workflowId) {
        boolean printing = device != null;
        TypesettingStatus expected = TypesettingStatus.CONFIRMING;
        if (workflowId != null && workflowId.equals(info.getConfirmationWorkflowId())) {
            expected = printing ? TypesettingStatus.DISPATCH_IN_PROGRESS : TypesettingStatus.CONFIRM_IN_PROGRESS;
        }
        String expectedStatus = expected == TypesettingStatus.DISPATCH_IN_PROGRESS && info instanceof TypesettingResultInfo
                ? TypesettingStatus.CONFIRM_IN_PROGRESS.getCode() : expected.getCode();
        if (!expectedStatus.equals(info.getStatus())) {
            String message = printing ? "只有待确认的排版记录才能确认打印" : "只有待确认的排版记录才能确认排版";
            throw new TypesettingPreAlgorithmValidationException(message + "，当前状态：" + info.getStatus());
        }
        if (printing) validateConfirmPrintPreconditions(info); else validateConfirmLayoutPreconditions(info);
        TypesettingLayoutMode mode = TypesettingLayoutMode.fromCode(StringUtils.isNotBlank(requestedMode) ? requestedMode : info.getLayoutMode());
        if (info.getElement() == null || StringUtils.isBlank(info.getElement().getNestedSvg())) throw new TypesettingPreAlgorithmValidationException("排版信息缺少 nestedSvg，无法确认" + (printing ? "打印" : "排版"));
        if (info.getElement().getWidth() == null || info.getElement().getHeight() == null
                || info.getElement().getWidth().signum() <= 0 || info.getElement().getHeight().signum() <= 0) throw new TypesettingPreAlgorithmValidationException("印版宽高必须大于零");
        if (!layoutModeBuildServiceMap.containsKey(mode)) throw new TypesettingPreAlgorithmValidationException("未找到排版模式构建服务: " + mode.getCode());
        if (requireManufacturerMetaId(mode) && StringUtils.isBlank(info.getManufacturerMetaId())) throw new TypesettingPreAlgorithmValidationException("plt二维码排版缺少 manufacturerMetaId，无法生成队列编号与二维码");
        if (printing) {
            if (isSublimationTypesetting(info) && mode != TypesettingLayoutMode.LARGE_VISION_LAYOUT) throw new TypesettingPreAlgorithmValidationException("热升华印版只允许使用大视觉排版直接下发");
            if (StringUtils.isBlank(info.getManufacturerMetaId())) throw new TypesettingPreAlgorithmValidationException("印版所属工厂不能为空");
            findDeviceCfgByDeviceCode(info.getManufacturerMetaId(), device);
        }
        return mode;
    }

    private void validateConfirmLayoutPreconditions(TypesettingInfo typesettingInfo) {
        try {
            if (isSublimationTypesetting(typesettingInfo)) {
                throw new IllegalArgumentException("热升华印版不允许确认排版，必须直接下发");
            }
            validateNoSecondaryTypesettingCells(typesettingInfo);
        } catch (IllegalArgumentException | IllegalStateException e) {
            throw new TypesettingPreAlgorithmValidationException(e.getMessage(), e);
        }
    }

    private String currentConfirmationWorkflowId() {
        String workflowId = RemoteGraphics.workflowId();
        return workflowId == null ? UUID.randomUUID().toString() : workflowId;
    }

    private void beginConfirmation(TypesettingInfo info, TypesettingStatus status, String workflowId) {
        if (workflowId.equals(info.getConfirmationWorkflowId())) {
            return;
        }
        boolean reserved = info instanceof TypesettingResultInfo
                ? domainTypesettingService.reserveConfirmation(info, info.getStatus(), status.getCode(), workflowId)
                : domainTypesettingService.reserveConfirmation(info.getId(), info.getManufacturerMetaId(), status, workflowId);
        if (!reserved) {
            throw new TypesettingPreAlgorithmValidationException("印版状态已变化，无法确认或下发：" + info.getId());
        }
        info.setConfirmationPreviousStatus(info.getStatus());
        info.setConfirmationWorkflowId(workflowId);
        info.setStatus(status.getCode());
        info.setRemark(null);
    }

    private void restoreConfirmationAfterFailure(TypesettingInfo info, String workflowId, String reason) {
        if (info == null || info.getId() == null || !workflowId.equals(info.getConfirmationWorkflowId())) {
            return;
        }
        // The algorithm can report a result even if the HTTP submission fails locally.
        // A callback already holding this lock will apply the outcome itself.
        List<String> keys = buildFormeCallbackLockKeys(info.getId());
        String token;
        try {
            token = acquireOperationLocks(keys, "印版回调正在处理");
        } catch (IllegalStateException callbackInProgress) {
            log.info("印版回调正在处理，暂不回退，recordId={}, workflowId={}", info.getId(), workflowId);
            return;
        }
        try {
            domainTypesettingService.restoreConfirmation(info, workflowId, reason);
        } finally {
            releaseOperationLocks(keys, token);
        }
    }

    /**
     * 组装印版生成请求（FormeGenerationRequest）。
     *
     * <p>请求包含四部分：
     * <ul>
     *   <li>forme：输入的 nestedSvg、margin、marks、anchorPoints；</li>
     *   <li>outputs：算法需要输出的 json/plt/svg 文件配置；</li>
     *   <li>uploadConfig：上传 OSS 的 STS 与目录；</li>
     *   <li>callbackConfig：异步回调地址与业务透传 ID。</li>
     * </ul>
     */
    private FormeGenerationRequest buildFormeGenerationRequest(TypesettingInfo typesettingInfo,
                                                               TypesettingLayoutMode layoutMode,
                                                               String businessId) {
        FormeGenerationRequest request = new FormeGenerationRequest();
        // element 原始宽高（单位 mm），必须由入参提供
        BigDecimal nestedWidth = typesettingInfo.getElement() != null ? typesettingInfo.getElement().getWidth() : null;
        BigDecimal nestedHeight = typesettingInfo.getElement() != null ? typesettingInfo.getElement().getHeight() : null;
        if (nestedWidth == null || nestedHeight == null) {
            throw new IllegalArgumentException("buildFormeGenerationRequest 缺少必要参数：nestedWidth 和 nestedHeight 必须有入参");
        }
        SvgRootSize rawNestedSize = resolveRawNestedSize(typesettingInfo);
        if (rawNestedSize != null) {
            nestedWidth = rawNestedSize.width;
            nestedHeight = rawNestedSize.height;
        }
        BigDecimal marginHeight = BigDecimal.valueOf(TAG_STRIP_HEIGHT_MM);

        // 1) 选择当前 mode 对应的独立构建 service
        TypesettingLayoutModeBuildService modeBuildService = layoutModeBuildServiceMap.get(resolveLayoutRuleMode(layoutMode));
        if (modeBuildService == null) {
            throw new IllegalArgumentException("未找到排版模式构建服务: " + layoutMode.getCode());
        }
        // 2) 组装构建上下文（统一单位：mm）
        FormeBuildContext buildContext = new FormeBuildContext();
        buildContext.setTypesettingInfo(typesettingInfo);
        buildContext.setBusinessId(businessId);
        buildContext.setNestedWidth(nestedWidth);
        buildContext.setNestedHeight(nestedHeight);
        buildContext.setMarginHeight(marginHeight);
        buildContext.setElementAResolver(this::extractElementA);
        buildContext.setPlateNameSupplier(() -> generatePrintingPlateName(typesettingInfo.getManufacturerMetaId()));
        buildContext.setPlateNameBBSupplier(() -> generatePrintingPlateName(typesettingInfo.getManufacturerMetaId()));
        buildContext.setQrDataUriGenerator(content -> buildQrCodeDataUri(typesettingInfo.getManufacturerMetaId(), content));
        // 3) 获取模式构建结果（margin/marks/anchors/outputs/uploadPath）
        FormeLayoutBuildResult modeResult = modeBuildService.build(buildContext);

        // 4) 回填 forme 基础输入
        FormeGenerationRequest.FormeInfo formeInfo = new FormeGenerationRequest.FormeInfo();
        formeInfo.setKnife(resolveFormeKnife(typesettingInfo));
        formeInfo.setSvgUrl(buildCompleteOssUrl(typesettingInfo.getElement().getNestedSvg()));
        formeInfo.setMargin(modeResult.getMargin());
        formeInfo.setMarks(modeResult.getMarks());
        formeInfo.setAnchorPoints(modeResult.getAnchorPoints());
        FormeGenerationRequest.MachiningManifest machiningManifest = new FormeGenerationRequest.MachiningManifest();
        machiningManifest.setItems(buildMachiningItems(typesettingInfo));
        formeInfo.setMachiningManifest(machiningManifest);
        request.setForme(formeInfo);
        request.setOutputs(modeResult.getOutputs());

        if (layoutMode != TypesettingLayoutMode.LARGE_VISION_LAYOUT) {
            applySpecialCraftMarkStrategies(typesettingInfo, request);
            mergeFormeMarkResources(typesettingInfo, request);
        }
        syncTypesettingElementSizeAfterFormeExpand(typesettingInfo, request, rawNestedSize);

        // 5) 注入上传配置（STS + mode 专属上传路径）
        ObjectStorageTempAuthConfig objectStorageTempAuthConfig = aliCloudAuthService.getObjectStorageTempAuthConfig(businessId);
        UploadConfig uploadConfig = new UploadConfig();
        uploadConfig.setUploadPath(appendManufacturerMetaIdToUploadPath(modeResult.getUploadPath(), typesettingInfo));
        uploadConfig.setOssConfig(objectStorageTempAuthConfig);
        request.setUploadConfig(uploadConfig);

        // 6) 配置异步回调
        CallbackConfig callbackConfig = new CallbackConfig();
        callbackConfig.setCallbackUrl(generateFormeUrl);
        CallbackCustomValue callbackCustomValue = new CallbackCustomValue();
        String workflowId = typesettingInfo.getConfirmationWorkflowId();
        callbackCustomValue.setId(workflowId == null ? typesettingInfo.getId() : typesettingInfo.getId() + "#" + workflowId);
        callbackConfig.setCallbackCustomValue(callbackCustomValue);
        request.setCallbackConfig(callbackConfig);
        return request;
    }


    private List<FormeGenerationRequest.MachiningItem> buildMachiningItems(TypesettingInfo typesettingInfo) {
        var cells = typesettingInfo == null ? null : typesettingInfo.getTypesettingCells();
        return buildSliceItems(machiningPieces(cells));
    }

    /** 小块裁切、反面开槽和开背共用同一批零件，保留来源顺序。 */
    private List<ProductionPiece> machiningPieces(List<TypesettingSourceCell> cells) {
        if (CollectionUtils.isEmpty(cells)) {
            return List.of();
        }
        Set<String> partIds = cells.stream()
                .filter(Objects::nonNull)
                .filter(cell -> TypesettingSourceType.PART.getCode().equals(cell.getSourceType()))
                .map(TypesettingSourceCell::getSourceId)
                .filter(StringUtils::isNotBlank)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        if (partIds.isEmpty()) {
            return List.of();
        }
        Map<String, ProductionPiece> pieces = productionPieceService.findByIds(partIds);
        return partIds.stream().map(pieces::get).filter(Objects::nonNull).toList();
    }

    private List<FormeGenerationRequest.MachiningItem> buildSliceItems(Collection<ProductionPiece> pieces) {
        List<FormeGenerationRequest.MachiningItem> result = new ArrayList<>();
        for (ProductionPiece piece : pieces) {
            if (StringUtils.isBlank(piece.getId()) || piece.getProcedureFlow() == null
                    || CollectionUtils.isEmpty(piece.getProcedureFlow().getNodes())) {
                continue;
            }
            for (ProcedureFlowNode node : piece.getProcedureFlow().getNodes()) {
                if (node == null || !"小块裁切".equals(node.getNodeName())
                        || CollectionUtils.isEmpty(node.getParamConfigs())) {
                    continue;
                }
                for (MTOProductSpecDTO.ProcessParamConfigDTO config : node.getParamConfigs()) {
                    if (config == null || config.getParam() == null) {
                        continue;
                    }
                    // 仅映射 xs/ys，兼容参数 DTO 与 Map，不透传工艺元数据。
                    var grid = new JSONObject(config.getParam());
                    if (grid.get("xs") == null && grid.get("ys") == null) {
                        continue;
                    }
                    // 数据库存储 cm，印版生成算法使用 mm；只转换请求副本。
                    var param = new FormeGenerationRequest.MachiningParam();
                    param.setXs(convertSliceCoordinatesToMm(grid.getList("xs", BigDecimal.class)));
                    param.setYs(convertSliceCoordinatesToMm(grid.getList("ys", BigDecimal.class)));
                    param.setType("GRID");
                    FormeGenerationRequest.MachiningItem machiningConfig = new FormeGenerationRequest.MachiningItem();
                    machiningConfig.setCompId(piece.getId());
                    machiningConfig.setCompType(MachiningCompType.PART.getCode());
                    machiningConfig.setMachiningType("CUTTING");
                    machiningConfig.setKnife("SP7");
                    machiningConfig.setParam(param);
                    result.add(machiningConfig);
                    break;
                }
                if (!result.isEmpty() && piece.getId().equals(result.get(result.size() - 1).getCompId())) {
                    break;
                }
            }
        }
        return result;
    }

    private List<BigDecimal> convertSliceCoordinatesToMm(List<BigDecimal> coordinates) {
        return coordinates == null ? null : coordinates.stream()
                .map(value -> value == null ? null : value.multiply(BigDecimal.TEN))
                .collect(Collectors.toList());
    }

    private String resolveFormeKnife(TypesettingInfo typesettingInfo) {
        return isCoverBoardPartOnlyTypesetting(typesettingInfo)
                ? FormeGenerationElementType.VIBRATION_KNIFE.getCode()
                : FormeGenerationElementType.DRAG_KNIFE.getCode();
    }

    private boolean isCoverBoardPartOnlyTypesetting(TypesettingInfo typesettingInfo) {
        return typesettingInfo != null
                && !CollectionUtils.isEmpty(typesettingInfo.getTypesettingCells())
                && typesettingInfo.getTypesettingCells().stream()
                .allMatch(cell -> cell != null && TypesettingSourceType.PART.getCode().equals(cell.getSourceType()))
                && hasProcedureNode(typesettingInfo.getProcedureFlow(), "覆板");
    }


    private void applySpecialCraftMarkStrategies(TypesettingInfo typesettingInfo, FormeGenerationRequest formeRequest) {
        if (specialCraftMarkStrategies == null || specialCraftMarkStrategies.isEmpty()) {
            return;
        }
        for (SpecialCraftMarkStrategy strategy : specialCraftMarkStrategies) {
            if (strategy == null) {
                continue;
            }
            strategy.apply(typesettingInfo, formeRequest);
        }
    }

    /**
     * 将印版生成阶段的最终外扩尺寸同步回排版元素。
     *
     * <p>confirmLayout / confirmPrint 会通过 forme.margin 在原 nestedSvg 四周追加标签条、定位点或辅助线区域。
     * 算法请求提交后、回调返回前，列表和后续打印任务仍读取 typesetting.element.width/height，
     * 因此需要在所有外扩参数处理完成后，把展示/落库尺寸同步为原印版尺寸 + 四边 margin。
     * 同步时同样优先使用 nestedSvg 原始尺寸，避免反面印版的 element.width/height 被重复外扩。</p>
     */
    private void syncTypesettingElementSizeAfterFormeExpand(TypesettingInfo typesettingInfo,
                                                            FormeGenerationRequest formeRequest,
                                                            SvgRootSize rawNestedSize) {
        if (typesettingInfo == null || typesettingInfo.getElement() == null || formeRequest == null
                || formeRequest.getForme() == null || formeRequest.getForme().getMargin() == null) {
            return;
        }
        TypesettingElement element = typesettingInfo.getElement();
        if (element.getWidth() == null || element.getHeight() == null) {
            return;
        }
        BigDecimal baseWidth = rawNestedSize != null ? rawNestedSize.width : element.getWidth();
        BigDecimal baseHeight = rawNestedSize != null ? rawNestedSize.height : element.getHeight();
        FormeGenerationRequest.Margin margin = formeRequest.getForme().getMargin();
        BigDecimal expandedWidth = baseWidth
                .add(BigDecimal.valueOf(defaultMarginValue(margin.getLeft())))
                .add(BigDecimal.valueOf(defaultMarginValue(margin.getRight())));
        BigDecimal expandedHeight = baseHeight
                .add(BigDecimal.valueOf(defaultMarginValue(margin.getTop())))
                .add(BigDecimal.valueOf(defaultMarginValue(margin.getBottom())));
        element.setWidth(expandedWidth);
        element.setHeight(expandedHeight);
    }

    private int defaultMarginValue(Integer value) {
        return value == null ? 0 : value;
    }

    /**
     * 从 nestedSvg 根节点读取原始排版宽高。
     *
     * <p>confirmLayout / confirmPrint 为了列表展示会把 element.width/height 同步为扩边后的印版尺寸。
     * 如果后续重复确认或生成 mirror 印版时继续使用已扩边的 element.height，底部标签条坐标会被重复推高
     * （例如 double-side mirror 的 bottom mark 会多出上下 20mm 标签条）。因此构建算法请求时优先以
     * nestedSvg 根节点尺寸作为真正的原始 nested 尺寸，下载或解析失败时再退回 element.width/height。</p>
     */
    private SvgRootSize resolveRawNestedSize(TypesettingInfo typesettingInfo) {
        if (typesettingInfo == null || typesettingInfo.getElement() == null
                || StringUtils.isBlank(typesettingInfo.getElement().getNestedSvg())) {
            return null;
        }
        try {
            return scanNestedSvg(typesettingInfo.getElement().getNestedSvg(), this::readSvgRootSize);
        } catch (Exception e) {
            log.warn("解析 nestedSvg 原始尺寸失败，回退使用 element.width/height: typesettingId={}, nestedSvg={}, error={}",
                    typesettingInfo.getTypesettingId(), typesettingInfo.getElement().getNestedSvg(), e.getMessage());
            return null;
        }
    }

    private SvgRootSize readSvgRootSize(XMLStreamReader xml) throws XMLStreamException {
        SvgRootSize size = readSvgRootDimensions(xml);
        return size != null && isPositiveDimension(size.width) && isPositiveDimension(size.height) ? size : null;
    }

    private SvgRootSize readSvgRootDimensions(XMLStreamReader xml) throws XMLStreamException {
        while (xml.hasNext() && xml.getEventType() != XMLStreamConstants.START_ELEMENT) {
            xml.next();
        }
        if (xml.getEventType() != XMLStreamConstants.START_ELEMENT || !"svg".equalsIgnoreCase(xml.getLocalName())) {
            return null;
        }
        BigDecimal width = null;
        BigDecimal height = null;
        String viewBox = null;
        for (int index = 0; index < xml.getAttributeCount(); index++) {
            switch (xml.getAttributeLocalName(index).toLowerCase(Locale.ROOT)) {
                case "width" -> width = svgLength(xml.getAttributeValue(index));
                case "height" -> height = svgLength(xml.getAttributeValue(index));
                case "viewbox" -> viewBox = xml.getAttributeValue(index);
                default -> { }
            }
        }
        if ((width == null || height == null) && StringUtils.isNotBlank(viewBox)) {
            String[] dimensions = viewBox.trim().split("[\\s,]+");
            if (dimensions.length == 4) {
                if (width == null) {
                    width = new BigDecimal(dimensions[2]);
                }
                if (height == null) {
                    height = new BigDecimal(dimensions[3]);
                }
            }
        }
        return new SvgRootSize(width, height);
    }

    private boolean isPositiveDimension(BigDecimal value) {
        return value != null && value.signum() > 0;
    }

    private BigDecimal svgLength(String attribute) {
        if (attribute == null) {
            return null;
        }
        Matcher matcher = SVG_LENGTH_PATTERN.matcher(attribute);
        return matcher.matches() ? new BigDecimal(matcher.group(1)) : null;
    }

    private static class SvgRootSize {
        private final BigDecimal width;
        private final BigDecimal height;

        private SvgRootSize(BigDecimal width, BigDecimal height) {
            this.width = width;
            this.height = height;
        }
    }

    private void mergeFormeMarkResources(TypesettingInfo typesettingInfo, FormeGenerationRequest formeRequest) {
        if (typesettingInfo == null || formeRequest == null || formeRequest.getForme() == null
                || formeRequest.getForme().getMarks() == null || formeRequest.getForme().getMarks().isEmpty()) {
            return;
        }
        LinkedHashMap<String, String> markMap = new LinkedHashMap<>();
        if (typesettingInfo.getMarks() != null && !typesettingInfo.getMarks().isEmpty()) {
            markMap.putAll(typesettingInfo.getMarks());
        }
        LinkedHashSet<String> existingValues = new LinkedHashSet<>(markMap.values());
        int index = resolveNextFormeMarkIndex(markMap);
        for (FormeGenerationRequest.Mark mark : formeRequest.getForme().getMarks()) {
            if (mark == null || StringUtils.isBlank(mark.getImg())) {
                continue;
            }
            if (existingValues.add(mark.getImg())) {
                markMap.put("formeMarkImg_" + index, mark.getImg());
                index++;
            }
        }
        if (!markMap.isEmpty()) {
            typesettingInfo.setMarks(markMap);
        }
    }

    private int resolveNextFormeMarkIndex(Map<String, String> markMap) {
        if (markMap == null || markMap.isEmpty()) {
            return 0;
        }
        int maxIndex = -1;
        for (String key : markMap.keySet()) {
            if (StringUtils.isBlank(key) || !key.startsWith("formeMarkImg_")) {
                continue;
            }
            String suffix = key.substring("formeMarkImg_".length());
            if (StringUtils.isBlank(suffix)) {
                continue;
            }
            try {
                maxIndex = Math.max(maxIndex, Integer.parseInt(suffix));
            } catch (Exception ignored) {
                // ignore malformed key and continue
            }
        }
        return maxIndex + 1;
    }

    private TypesettingInfo resolveMirrorTypesettingInfo(TypesettingInfo origin) {
        if (mirrorFormeStrategies == null || mirrorFormeStrategies.isEmpty()) {
            return null;
        }
        return mirrorFormeStrategies.stream()
                .filter(strategy -> strategy != null && strategy.supports(origin))
                .findFirst()
                .map(strategy -> strategy.buildMirrorTypesettingInfo(origin))
                .orElse(null);
    }


    private String resolveMirrorFormeBusinessId(TypesettingInfo mirrorTypesettingInfo, String originBusinessId) {
        if (mirrorTypesettingInfo != null && StringUtils.isNotBlank(mirrorTypesettingInfo.getTypesettingId())) {
            return mirrorTypesettingInfo.getTypesettingId() + buildMirrorTemplateSuffix(mirrorTypesettingInfo.getTemplateCode());
        }
        return originBusinessId + "-Mirror";
    }

    private TypesettingInfo findMirrorTypesettingInfo(TypesettingInfo origin) {
        if (origin == null) {
            return null;
        }
        for (String mirrorTypesettingId : buildMirrorTypesettingIdCandidates(origin)) {
            TypesettingInfo mirror = findMirrorTypesettingInfoByTemplate(mirrorTypesettingId, origin.getTemplateCode());
            if (mirror != null && StringUtils.isNotBlank(mirror.getId())) {
                return mirror;
            }
        }
        return null;
    }

    private TypesettingInfo findMirrorTypesettingInfoByTemplate(String mirrorTypesettingId, String templateCode) {
        TypesettingInfo mirror = domainTypesettingService.findTypesettingByTypesettingIdAndTemplateCode(mirrorTypesettingId, templateCode);
        if (mirror != null && StringUtils.isNotBlank(mirror.getId())) {
            return mirror;
        }
        if (StringUtils.isBlank(templateCode) || "1/1".equals(templateCode)) {
            return domainTypesettingService.findTypesettingByTypesettingId(mirrorTypesettingId);
        }
        return null;
    }

    private List<String> buildMirrorTypesettingIdCandidates(TypesettingInfo origin) {
        List<String> candidates = new ArrayList<>();
        if (StringUtils.isNotBlank(origin.getTypesettingId())) {
            candidates.add(origin.getTypesettingId() + "-Mirror");
        }
        if (StringUtils.isNotBlank(origin.getId())) {
            candidates.add(origin.getId() + "-Mirror");
        }
        return candidates.stream().filter(StringUtils::isNotBlank).distinct().collect(Collectors.toList());
    }

    private String buildMirrorTemplateSuffix(String templateCode) {
        if (StringUtils.isBlank(templateCode) || "1/1".equals(templateCode)) {
            return "";
        }
        return "-" + templateCode.replaceAll("[^A-Za-z0-9_-]", "_");
    }

    private void ensureMirrorTypesettingExists(TypesettingInfo mirrorTypesettingInfo, String workflowId) {
        if (mirrorTypesettingInfo == null || StringUtils.isBlank(mirrorTypesettingInfo.getTypesettingId())) {
            return;
        }
        TypesettingInfo existing = findMirrorRecord(mirrorTypesettingInfo);
        if (existing != null && (TypesettingStatus.isFormeInProgress(existing.getStatus())
                || !domainTypesettingService.reserveConfirmation(existing,
                existing.getStatus(), mirrorTypesettingInfo.getStatus(), workflowId))) {
            throw new IllegalStateException("反面印版状态已变化：" + existing.getId());
        }
        String previousStatus = existing == null ? null : existing.getStatus();
        mirrorTypesettingInfo.setRemark(null);
        mirrorTypesettingInfo.setConfirmationWorkflowId(workflowId);
        mirrorTypesettingInfo.setConfirmationPreviousStatus(
                StringUtils.defaultIfBlank(previousStatus, TypesettingStatus.CONFIRMING.getCode()));
        if (existing == null) {
            mirrorTypesettingInfo.setId(null);
            TypesettingInfo created = domainTypesettingService.addTypesetting(mirrorTypesettingInfo);
            if (created != null && StringUtils.isNotBlank(created.getId())) {
                mirrorTypesettingInfo.setId(created.getId());
            } else {
                TypesettingInfo persisted = findMirrorRecord(mirrorTypesettingInfo);
                if (persisted != null && StringUtils.isNotBlank(persisted.getId())) {
                    mirrorTypesettingInfo.setId(persisted.getId());
                }
            }
            return;
        }
        mirrorTypesettingInfo.setId(existing.getId());
        mirrorTypesettingInfo.setCreateTime(existing.getCreateTime());
        domainTypesettingService.updateTypesetting(mirrorTypesettingInfo);
    }

    private TypesettingInfo findMirrorRecord(TypesettingInfo mirror) {
        if (mirror instanceof TypesettingResultInfo) {
            return typesettingResultService.findInfoByTemplate(
                    mirror.getManufacturerMetaId(), mirror.getTypesettingId(), mirror.getTemplateCode());
        }
        return domainTypesettingService.findTypesettingByTypesettingIdAndTemplateCode(
                mirror.getTypesettingId(), mirror.getTemplateCode());
    }

    private void mergeAnchorPointMarks(TypesettingInfo typesettingInfo, List<FormeGenerationRequest.AnchorPoint> anchors) {
        if (typesettingInfo == null || CollectionUtils.isEmpty(anchors)) {
            return;
        }
        LinkedHashMap<String, String> markMap = new LinkedHashMap<>();
        if (typesettingInfo.getMarks() != null && !typesettingInfo.getMarks().isEmpty()) {
            markMap.putAll(typesettingInfo.getMarks());
        }
        int anchorIndex = 0;
        for (FormeGenerationRequest.AnchorPoint anchorPoint : anchors) {
            if (anchorPoint == null || StringUtils.isBlank(anchorPoint.getSvg())) {
                continue;
            }
            markMap.put("anchorPointSvg_" + anchorIndex, anchorPoint.getSvg());
            anchorIndex++;
        }
        if (!markMap.isEmpty()) {
            typesettingInfo.setMarks(markMap);
        }
    }

    /**
     * 提取元素 A（typesettingId 标识）。
     *
     * <p>confirmLayout / confirmPrint 生成 elementF 标签时始终使用当前排版记录的
     * 完整 typesettingId（镜像印版保留 -Mirror 后缀），缺失时再兜底当前记录 id。
     */
    private String extractElementA(TypesettingInfo typesettingInfo) {
        String typesettingId = typesettingInfo.getTypesettingId();
        return StringUtils.isNotBlank(typesettingId) ? typesettingId : typesettingInfo.getId();
    }

    /**
     * 镜像印版与正面印版属于同一次排版业务，印版标签上的 typesettingId 保持原值。
     */
    private String normalizeMirrorTypesettingId(String typesettingId) {
        if (StringUtils.isBlank(typesettingId)) {
            return typesettingId;
        }
        String mirrorSuffix = "-Mirror";
        return typesettingId.toLowerCase(Locale.ROOT).endsWith(mirrorSuffix.toLowerCase(Locale.ROOT))
                ? typesettingId.substring(0, typesettingId.length() - mirrorSuffix.length())
                : typesettingId;
    }

    /**
     * 生成元素 B（xxx.plt 文件名）。
     *
     * <p>号码来源：排版序号池（每工厂按 usageType 维护 1~10000 循环数组）。
     */
    private String generatePrintingPlateName(String manufacturerMetaId) {
        int nextSeq = typesettingSequencePoolService.nextSequence(manufacturerMetaId, TypesettingSequenceUsageType.PLT_FILE_NAME);
        return nextSeq + ".plt";
    }

    /**
     * 生成元素 C（二位码 data URI）。
     *
     * <p>这里不直接落 OSS，先返回 data URI 参与标签条 SVG 组装。
     */
    private String buildQrCodeDataUri(String manufacturerMetaId, String content) {
        // The isolated label renderer generates and trims the QR bitmap; MES passes content only.
        if(com.mes.application.command.graphics.RemoteGraphics.active())return "qr-content:"+Base64.getEncoder().encodeToString(content.getBytes(StandardCharsets.UTF_8));
        GenerateQrCodeRequest qrCodeRequest = new GenerateQrCodeRequest();
        qrCodeRequest.setManufacturerMetaId(manufacturerMetaId);
        qrCodeRequest.setContent(content);
        GenerateQrCodeResult qrCodeResult = generateQrCode(qrCodeRequest);
        return "data:image/png;base64," + qrCodeResult.getQrCodeBase64();
    }


    private String generateTypesettingId(String manufacturerMetaId) {
        long start = System.nanoTime();
        int nextSeq;
        try {
            nextSeq = typesettingSequencePoolService.nextSequence(manufacturerMetaId, TypesettingSequenceUsageType.LAYOUT_ID);
        } finally {
            log.info("toLayout step=sequence manufacturerMetaId={} elapsedMs={}", manufacturerMetaId, elapsedMs(start));
        }
        return "LAYOUT" + LocalDateTime.now().format(TYPESETTING_ID_TIME_FORMATTER) + nextSeq;
    }

    private String generateTypesettingResultId() {
        // 排版回调只携带批次号，使用全局唯一的批次号区分不同厂商同时提交的任务。
        String workflowId = RemoteGraphics.workflowId();
        return resultLayoutId(workflowId == null ? UUID.randomUUID().toString() : workflowId);
    }

    public static String resultLayoutId(String workflowId) {
        return RESULT_LAYOUT_ID_PREFIX + workflowId;
    }

    /**
     * 在提交算法前扣减 container 规格尺寸。
     * <p>兼容仅传前端 cell 的老调用；toLayout 主流程会在按 sourceId 补全 DB 零件/印版后，
     * 调用 {@link #applyToLayoutContainerWidthInset(LayoutConfirmRequest, List, List)}，避免前端未传
     * procedureFlow/materialConfig 时误走默认扣减。</p>
     */
    public void applyToLayoutContainerWidthInset(LayoutConfirmRequest request) {
        if (request == null) {
            return;
        }
        TypesettingLayoutMode layoutMode = TypesettingLayoutMode.fromCode(request.getLayoutMode());
        if (shouldSkipToLayoutContainerWidthInset(layoutMode)) {
            return;
        }
        boolean coverBoardProductionPieceOnlyLayout = isCoverBoardProductionPieceOnlyLayout(request.getTypesettingCells());
        applyContainerSizeInset(
                request,
                resolveContainerWidthInset(request.getTypesettingCells(), layoutMode),
                coverBoardProductionPieceOnlyLayout ? DEFAULT_CONTAINER_HEIGHT_INSET_COVER_BOARD_PARTS_MM : 0
        );
    }

    /**
     * 在提交算法前，基于已从 DB 补全的零件/印版数据扣减 container 规格尺寸。
     * <p>全部实际来源为零件且存在“覆板”工艺时固定扣减宽度 16mm、高度 40mm；其他场景优先按实际来源的
     * materialId + layoutMode 查询 width 内缩配置，未配置时默认扣减 28mm。</p>
     */
    public void applyToLayoutContainerWidthInset(LayoutConfirmRequest request,
                                                 List<ProductionPiece> productionPieces,
                                                 List<TypesettingInfo> typesettingInfos) {
        if (request == null) {
            return;
        }
        TypesettingLayoutMode layoutMode = TypesettingLayoutMode.fromCode(request.getLayoutMode());
        if (shouldSkipToLayoutContainerWidthInset(layoutMode)) {
            return;
        }
        boolean coverBoardProductionPieceOnlyLayout = isCoverBoardProductionPieceOnlyLayout(productionPieces, typesettingInfos);
        applyContainerSizeInset(
                request,
                resolveContainerWidthInset(productionPieces, typesettingInfos, layoutMode),
                coverBoardProductionPieceOnlyLayout ? DEFAULT_CONTAINER_HEIGHT_INSET_COVER_BOARD_PARTS_MM : 0
        );
    }

    private boolean shouldSkipToLayoutContainerWidthInset(TypesettingLayoutMode layoutMode) {
        return TypesettingLayoutMode.NORMALIZED_SHAPED_TYPESETTING == layoutMode
                || TypesettingLayoutMode.XY_CUTTING_AUX_LINE_CAIFU_A30_LARGE_BOARD == layoutMode
                || TypesettingLayoutMode.XY_CUTTING_AUX_LINE_CAIFU_OPEN_BACK_A30H_FILM == layoutMode
                || TypesettingLayoutMode.XY_CUTTING_AUX_LINE_CAIFU_OPEN_BACK_A30H_NO_FILM == layoutMode
                || TypesettingLayoutMode.XY_CUTTING_AUX_LINE_CAIFU_OPEN_BACK_A30PRO_NO_FILM == layoutMode
                || TypesettingLayoutMode.XY_CUTTING_AUX_LINE_CAIFU_A30_SMALL_GRAPH == layoutMode;
    }

    private void applyContainerSizeInset(LayoutConfirmRequest request, Integer widthInset, Integer heightInset) {
        if (request == null) {
            return;
        }
        if (CollectionUtils.isEmpty(request.getContainers())) {
            request.setContainers(new ArrayList<>(List.of(new LayoutConfirmRequest.ContainerInfo(1500, 1000))));
        }
        if (widthInset == null || widthInset <= 0) {
            return;
        }
        for (LayoutConfirmRequest.ContainerInfo container : request.getContainers()) {
            if (container == null || container.getWidth() == null) {
                continue;
            }
            int adjustedWidth = container.getWidth() - widthInset;
            if (adjustedWidth <= 0) {
                throw new IllegalArgumentException("containers.width 扣减内缩值后必须大于0");
            }
            Integer adjustedHeight = null;
            if (heightInset != null && heightInset > 0 && container.getHeight() != null) {
                adjustedHeight = container.getHeight() - heightInset;
                if (adjustedHeight <= 0) {
                    throw new IllegalArgumentException("containers.height 扣减内缩值后必须大于0");
                }
            }
            container.setWidth(adjustedWidth);
            if (adjustedHeight != null) {
                container.setHeight(adjustedHeight);
            }
        }
    }

    private Integer resolveContainerWidthInset(List<TypesettingProductionPieceVO> typesettingCells, TypesettingLayoutMode layoutMode) {
        if (isCoverBoardProductionPieceOnlyLayout(typesettingCells)) {
            return DEFAULT_CONTAINER_WIDTH_INSET_COVER_BOARD_PARTS_MM;
        }
        return resolveConfiguredContainerWidthInset(resolveSingleMaterialId(typesettingCells), layoutMode);
    }

    private Integer resolveContainerWidthInset(List<ProductionPiece> productionPieces,
                                               List<TypesettingInfo> typesettingInfos,
                                               TypesettingLayoutMode layoutMode) {
        if (isCoverBoardProductionPieceOnlyLayout(productionPieces, typesettingInfos)) {
            return DEFAULT_CONTAINER_WIDTH_INSET_COVER_BOARD_PARTS_MM;
        }
        return resolveConfiguredContainerWidthInset(resolveSingleMaterialId(productionPieces, typesettingInfos), layoutMode);
    }

    private Integer resolveConfiguredContainerWidthInset(String materialId, TypesettingLayoutMode layoutMode) {
        if (StringUtils.isNotBlank(materialId) && layoutMode != null && containerWidthInsetService != null) {
            TypesettingContainerWidthInset inset = containerWidthInsetService
                    .findByMaterialIdAndLayoutMode(materialId, resolveLayoutRuleMode(layoutMode).getCode());
            if (inset != null && inset.getWidthInset() != null) {
                return inset.getWidthInset();
            }
        }
        return DEFAULT_CONTAINER_WIDTH_INSET_STANDARD_MM;
    }

    private boolean isCoverBoardProductionPieceOnlyLayout(List<TypesettingProductionPieceVO> typesettingCells) {
        return isAllProductionPieceCells(typesettingCells) && hasAnyCoverBoardNode(typesettingCells);
    }

    private boolean isCoverBoardProductionPieceOnlyLayout(List<ProductionPiece> productionPieces, List<TypesettingInfo> typesettingInfos) {
        return !CollectionUtils.isEmpty(productionPieces)
                && CollectionUtils.isEmpty(typesettingInfos)
                && productionPieces.stream().allMatch(Objects::nonNull)
                && productionPieces.stream().anyMatch(piece -> hasProcedureNode(piece.getProcedureFlow(), "覆板"));
    }

    private boolean isAllProductionPieceCells(List<TypesettingProductionPieceVO> typesettingCells) {
        if (CollectionUtils.isEmpty(typesettingCells)) {
            return false;
        }
        return typesettingCells.stream()
                .allMatch(cell -> cell != null && TypesettingSourceType.PART.getCode().equals(cell.getSourceType()));
    }

    private boolean hasAnyCoverBoardNode(List<TypesettingProductionPieceVO> typesettingCells) {
        if (CollectionUtils.isEmpty(typesettingCells)) {
            return false;
        }
        return typesettingCells.stream()
                .anyMatch(this::hasCoverBoardNode);
    }

    private String resolveSingleMaterialId(List<TypesettingProductionPieceVO> typesettingCells) {
        if (typesettingCells == null) {
            return null;
        }
        return typesettingCells.stream()
                .filter(Objects::nonNull)
                .map(TypesettingProductionPieceVO::getMaterialConfig)
                .filter(Objects::nonNull)
                .map(MaterialConfig::getMaterialId)
                .filter(StringUtils::isNotBlank)
                .map(String::trim)
                .distinct()
                .limit(2)
                .reduce((first, second) -> {
                    throw new IllegalArgumentException("同一次排版只能根据一组 materialId + layoutMode 匹配 containers.width 内缩值");
                })
                .orElse(null);
    }

    private String resolveSingleMaterialId(List<ProductionPiece> productionPieces, List<TypesettingInfo> typesettingInfos) {
        Stream<String> productionPieceMaterialIds = productionPieces == null
                ? Stream.empty()
                : productionPieces.stream()
                .filter(Objects::nonNull)
                .map(ProductionPiece::getMaterialConfig)
                .filter(Objects::nonNull)
                .map(MaterialConfig::getMaterialId);
        Stream<String> typesettingMaterialIds = typesettingInfos == null
                ? Stream.empty()
                : typesettingInfos.stream()
                .filter(Objects::nonNull)
                .map(TypesettingInfo::getMaterialConfig)
                .filter(Objects::nonNull)
                .map(MaterialConfig::getMaterialId);
        return Stream.concat(productionPieceMaterialIds, typesettingMaterialIds)
                .filter(StringUtils::isNotBlank)
                .map(String::trim)
                // toLayout 已按材料名称校验同材料；同名材料可能来自不同订单并携带不同 ID。
                // 此处只需要一个代表 ID 查询容器内缩配置，不应再将 ID 不同判定为材料不同。
                .findFirst()
                .orElse(null);
    }

    public static boolean isResultLayoutId(String id) {
        return id != null && id.startsWith(RESULT_LAYOUT_ID_PREFIX) && id.length() > RESULT_LAYOUT_ID_PREFIX.length();
    }

    private NestingRequest buildNestingRequest(LayoutConfirmRequest request, String cacheKey,
                                               TypesettingInfo typesettingInfo, ToLayoutPreparation prepared) {
        TypesettingLayoutMode layoutMode = TypesettingLayoutMode.fromCode(request.getLayoutMode());
        boolean normalizedResult = typesettingInfo instanceof TypesettingResultInfo && layoutMode == TypesettingLayoutMode.NORMALIZED_SHAPED_TYPESETTING;
        if (!normalizedResult && StringUtils.isBlank(generateNestedFilesCallbackUrl)) {
            throw new IllegalArgumentException("排版回调地址未配置");
        }
        // 排版规则可能重排元素，不能改变占用、来源快照及标记汇总的顺序。
        List<ProductionPiece> productionPieces = new ArrayList<>(prepared.pieces());
        List<TypesettingInfo> typesettingInfos = new ArrayList<>(prepared.layouts());
        String callbackUrl = "grid_typesetting".equals(layoutMode.getLayoutCategory())
                || "vertical_typesetting".equals(layoutMode.getLayoutCategory())
                ? generateGridNestedFilesCallbackUrl : generateNestedFilesCallbackUrl;
        if (normalizedResult) {
            callbackUrl = normalizedLayoutCallbackUrl();
        }
        boolean expandSinglePiece = normalizedResult && typesettingInfos.isEmpty()
                && isSinglePieceOrderLayout(request.getOrderId(), productionPieces);
        if (normalizedResult && typesettingInfo instanceof TypesettingResultInfo resultInfo) {
            resultInfo.setSingleBoard(expandSinglePiece);
        }
        return buildNestingRequest(request, cacheKey, productionPieces, typesettingInfos, callbackUrl, expandSinglePiece);
    }

    private boolean isSinglePieceOrderLayout(String orderId, List<ProductionPiece> selectedPieces) {
        if (StringUtils.isBlank(orderId) || selectedPieces.size() != 1
                || !Integer.valueOf(1).equals(selectedPieces.getFirst().getQuantity())) {
            return false;
        }
        List<OrderItem> orderItems = orderItemService.findAllByOrderId(orderId);
        if (orderItems.size() != 1 || !Integer.valueOf(1).equals(orderItems.getFirst().getQuantity())) {
            return false;
        }
        // 已完成或不在待排版节点的工件也属于整单拆件数量。
        List<ProductionPiece> orderPieces = productionPieceService.findByOrderItemIds(layoutOrderItemIds(orderItems));
        return orderPieces.size() == 1
                && Integer.valueOf(1).equals(orderPieces.getFirst().getQuantity())
                && Objects.equals(orderPieces.getFirst().getId(), selectedPieces.getFirst().getId());
    }

    private void expandSinglePieceSvg(ProductionPiece piece, NestingRequest.Element element) {
        String original = element.getSvg();
        if (StringUtils.isBlank(original)) {
            throw new IllegalArgumentException("单件自动排版缺少工件 SVG 地址：" + element.getId());
        }
        // 已写回的 SVG 在重试时直接复用，避免恰好处在规格边界的尺寸再次进档。
        if (Objects.equals(original, piece.getAutoLayoutPaddedSvg())) {
            return;
        }
        byte[] svg = SvgResourceReader.read(buildCompleteOssUrl(original));
        SvgRootSize size = requireAutoLayoutSvgSize(svg, element.getId());
        compbusSvgPaddingService.expand(svg, size.width, size.height).ifPresent(expanded -> {
            SvgRootSize expandedSize = requireAutoLayoutSvgSize(expanded, element.getId());
            String expandedUrl = RemoteGraphics.saveSvg(expanded);
            productionPieceService.saveAutoLayoutPadding(piece, expandedSize.width.doubleValue(),
                    expandedSize.height.doubleValue(), expandedUrl, expanded.length);
            element.setSvg(expandedUrl);
            if (Objects.equals(element.getImg(), original)) {
                element.setImg(expandedUrl);
            }
        });
    }

    private SvgRootSize requireAutoLayoutSvgSize(byte[] svg, String elementId) {
        SvgRootSize size;
        try {
            size = SvgResourceReader.scanXml(new ByteArrayInputStream(svg), this::readSvgRootSize);
        } catch (IOException e) {
            throw new IllegalArgumentException("读取单件自动排版 SVG 尺寸失败：" + elementId, e);
        }
        if (size == null) {
            throw new IllegalArgumentException("单件自动排版 SVG 宽高无效：" + elementId);
        }
        return size;
    }

    private NestingRequest buildNestingRequest(LayoutConfirmRequest request, String cacheKey,
                                               List<ProductionPiece> productionPieces, List<TypesettingInfo> typesettingInfos,
                                               String callbackUrl, boolean expandSinglePiece) {
        TypesettingLayoutMode layoutMode = TypesettingLayoutMode.fromCode(request.getLayoutMode());
        TypesettingLayoutMode ruleMode = resolveLayoutRuleMode(layoutMode);
        boolean isVerticalTypesetting = "vertical_typesetting".equals(layoutMode.getLayoutCategory());
        boolean mirrorTypesettingTask = typesettingInfos.stream()
                .filter(Objects::nonNull)
                .map(TypesettingInfo::getTypesettingId)
                .anyMatch(typesettingId -> StringUtils.isNotBlank(typesettingId) && typesettingId.endsWith("-Mirror"));
        // 步骤备注2：计算本次排版全局血位标记（用于align/safeDistance）
        boolean hasBloodPiece = productionPieces.stream().anyMatch(this::isBloodPieceByCoordinates)
                || typesettingInfos.stream().anyMatch(info -> info != null && Boolean.TRUE.equals(info.getHaveBlood()));
        NestingRequestRuleService nestingRequestRuleService = nestingRequestRuleServiceMap.get(ruleMode);
        if (nestingRequestRuleService != null) {
            nestingRequestRuleService.arrangeElementSources(productionPieces, typesettingInfos);
        }
        Map<String, OrderItem> spliceItems = loadSpliceOrderItems(productionPieces);
        List<NestingRequest.Element> elements = new ArrayList<>();
        if (productionPieces != null) {
            for (ProductionPiece piece : productionPieces) {
                if (piece == null || StringUtils.isBlank(piece.getProductionPieceId())) {
                    continue;
                }
                NestingRequest.Element element = markedNestingElementService.buildMarkedElement(piece);
                if (element == null) {
                    if (StringUtils.isBlank(piece.getTemplateCode())) {
                        throw new IllegalArgumentException("生产工件缺少排版SVG地址：" + piece.getProductionPieceId());
                    }
                    element = new NestingRequest.Element();
                    element.setId(piece.getId());
                    if (StringUtils.isNotBlank(piece.getRouteSvg())) {
                        element.setSvg(piece.getRouteSvg());
                    } else if (piece.getMaskImageFile() != null && StringUtils.isNotBlank(piece.getMaskImageFile().getRawFile())) {
                        element.setSvg(piece.getMaskImageFile().getRawFile());
                    }
                    element.setCounts(piece.getQuantity() != null && piece.getQuantity() > 0 ? piece.getQuantity() : 1);
                    element.setForme(Boolean.FALSE);
                    String pieceImg = resolvePieceNestingImg(piece, mirrorTypesettingTask);
                    if (StringUtils.isNotBlank(pieceImg)) {
                        element.setImg(pieceImg);
                    }
                }
                if (expandSinglePiece) {
                    expandSinglePieceSvg(piece, element);
                }
                if (isVerticalTypesetting) {
                    element.setVMargin(0);
                    element.setHGravity("left");
                    element.setHMargin(0);
                }
                OrderItem spliceItem = spliceItems.get(piece.getOrderItemId());
                boolean spliceBleedPiece = isBleedFragment(piece) && (SpliceProcessStrategies.hasSpliceNode(piece.getProcedureFlow())
                        || spliceItem != null && SpliceProcessStrategies.hasSpliceNode(spliceItem.getProcedureFlow()));
                boolean spliceBleedHasVerticalCut = spliceBleedPiece && hasVerticalCut(spliceItem);
                if (spliceBleedPiece) {
                    // 拼接算法当前把主动出血边回写在左边（竖切）或上边（横切）。
                    // 排版时只记录旋转角度，让算法把主动出血边转到右侧后贴紧排放：
                    // 竖切旋转 180°，横切顺时针旋转 90°。
                    element.setRotation(spliceBleedHasVerticalCut ? 180 : 90);
                } else if (isBloodBasedRotationCandidate(piece)) {
                    element.setRotation(-90);
                }
                boolean currentPieceNeedRightAlign = isBloodPieceByCoordinates(piece);
                if (nestingRequestRuleService != null) {
                    nestingRequestRuleService.applyElementStyle(
                            element, currentPieceNeedRightAlign, hasBloodPiece, !typesettingInfos.isEmpty());
                }
                if (spliceBleedPiece) {
                    element.setAlign("right");
                    element.setSafeDistance(30D);
                } else {
                    applyElementAlignAndSafeDistance(element, hasBloodPiece, currentPieceNeedRightAlign);
                }
                elements.add(element);
            }
        }
        if (typesettingInfos != null) {
            for (TypesettingInfo info : typesettingInfos) {
                if (info == null) {
                    continue;
                }
                if (StringUtils.isBlank(info.getElement().getFormeSvg())) {
                    throw new IllegalArgumentException("排版信息缺少参与排版的maskSvg：" + info.getTypesettingId());
                }
                NestingRequest.Element element = new NestingRequest.Element();
                element.setId(info.getId());
                element.setImg(info.getElement().getFormeSvg());
                element.setSvg(info.getElement().getFormeSvg());
                element.setCounts(info.getQuantity() != null && info.getQuantity() > 0 ? info.getQuantity() : 1);
                element.setForme(Boolean.TRUE);
                if (isVerticalTypesetting) {
                    element.setVMargin(0);
                    element.setHGravity("left");
                    element.setHMargin(0);
                }
                if (nestingRequestRuleService != null) {
                    nestingRequestRuleService.applyElementStyle(
                            element, Boolean.TRUE.equals(info.getHaveBlood()), hasBloodPiece, !typesettingInfos.isEmpty());
                }
                applyElementAlignAndSafeDistance(element, hasBloodPiece, Boolean.TRUE.equals(info.getHaveBlood()));
                elements.add(element);
            }
        }

        if (elements.isEmpty()) {
            throw new IllegalArgumentException("生产工件和排版信息均无可用于排版的有效元素");
        }

        List<NestingRequest.Container> containers = new ArrayList<>();
        if (request.getContainers() != null && !request.getContainers().isEmpty()) {
            for (LayoutConfirmRequest.ContainerInfo requestContainer : request.getContainers()) {
                if (requestContainer == null || requestContainer.getWidth() == null || requestContainer.getHeight() == null) {
                    continue;
                }
                NestingRequest.Container container = new NestingRequest.Container();
                container.setWidth(requestContainer.getWidth());
                container.setHeight(requestContainer.getHeight());
                containers.add(container);
            }
        }
        if (containers.isEmpty()) {
            NestingRequest.Container defaultContainer = new NestingRequest.Container();
            defaultContainer.setWidth(1500);
            defaultContainer.setHeight(1000);
            containers.add(defaultContainer);
        }
        NestingRequest.NestManifest manifest = new NestingRequest.NestManifest();
        if (layoutMode == TypesettingLayoutMode.NORMALIZED_SHAPED_TYPESETTING) {
            manifest.setNorm(Boolean.TRUE);
        }
        NestingRequestComposeService composeService = nestingRequestComposeServiceMap.get(ruleMode);
        manifest.setSpacing(composeService == null ? ruleMode.getNestingSpacingMm() : composeService.resolveSpacing(ruleMode));
        manifest.setRequirePlt(Boolean.TRUE);
        manifest.setContainers(containers);
        long composeStart = System.nanoTime();
        manifest.setElements(composeService == null
                ? elements
                : composeService.composeElements(request.getManufacturerMetaId(), cacheKey, elements, containers));
        nestingManifestStrategy.apply(manifest, productionPieces, typesettingInfos);
        log.info("toLayout step=compose layoutId={} elapsedMs={}", cacheKey, elapsedMs(composeStart));

        CallbackConfig callbackConfig = new CallbackConfig();
        callbackConfig.setCallbackUrl(callbackUrl);
        CallbackCustomValue callbackCustomValue = new CallbackCustomValue();
        callbackCustomValue.setId(cacheKey);
        callbackConfig.setCallbackCustomValue(callbackCustomValue);

        long authStart = System.nanoTime();
        ObjectStorageTempAuthConfig objectStorageTempAuthConfig = aliCloudAuthService.getObjectStorageTempAuthConfig(cacheKey);
        log.info("toLayout step=ossAuth layoutId={} elapsedMs={}", cacheKey, elapsedMs(authStart));
        UploadConfig uploadConfig = new UploadConfig();
        uploadConfig.setUploadPath(buildLayoutUploadPath(request.getManufacturerMetaId(), cacheKey));
        uploadConfig.setOssConfig(objectStorageTempAuthConfig);
        //配置callback信息

        NestingRequest nestingRequest = new NestingRequest();
        nestingRequest.setNestManifest(manifest);
        nestingRequest.setUploadConfig(uploadConfig);
        nestingRequest.setCallbackConfig(callbackConfig);
        return nestingRequest;
    }

    /**
     * 解析生产工件本次提交给排版的数量。
     *
     * <p>留白零件在算法请求中按一张已生成的 forme / 印版 SVG 参与排版，
     * 因此无论前端带入多少待排版数量，本次 toLayout 都固定提交 1，
     * 同时回写 request.typesettingCells，保证缓存与后续 typesettingCells 持久化数量一致。</p>
     */
    private Integer resolveProductionPieceLayoutQuantity(ProductionPiece piece, Integer requestedQuantity) {
        if (hasLiubaiProcedure(piece)) {
            return 1;
        }
        return requestedQuantity;
    }

    /**
     * 判断生产工件是否带有“留白xxx”工艺。
     *
     * <p>留白预处理会把矩形 mask 外扩并生成新的 mask SVG；toLayout 组装算法元素时，
     * 这类零件需要按 forme 元素参与排版，确保算法侧按已处理后的外框 SVG 处理。</p>
     */
    private boolean hasLiubaiProcedure(ProductionPiece piece) {
        if (piece == null) {
            return false;
        }
        if (piece.getMarks() != null && piece.getMarks().keySet().stream()
                .filter(Objects::nonNull)
                .anyMatch(key -> key.startsWith("liubai-") || key.contains("留白"))) {
            return true;
        }
        if (StringUtils.isNotBlank(piece.getProcessingFlow()) && piece.getProcessingFlow().contains("留白")) {
            return true;
        }
        ProcedureFlow procedureFlow = piece.getProcedureFlow();
        if (procedureFlow == null || procedureFlow.getNodes() == null) {
            return false;
        }
        for (ProcedureFlowNode node : procedureFlow.getNodes()) {
            if (node == null) {
                continue;
            }
            if (StringUtils.isNotBlank(node.getNodeName()) && node.getNodeName().contains("留白")) {
                return true;
            }
            if (node.getParamConfigs() != null && JSON.toJSONString(node.getParamConfigs()).contains("留白")) {
                return true;
            }
        }
        return false;
    }

    private Map<String, OrderItem> loadSpliceOrderItems(List<ProductionPiece> pieces) {
        Map<String, OrderItem> result = new HashMap<>();
        if (pieces == null) return result;
        Set<String> ids = pieces.stream().filter(this::isBleedFragment)
                .map(ProductionPiece::getOrderItemId).filter(StringUtils::isNotBlank).collect(Collectors.toSet());
        if (!ids.isEmpty()) {
            for (OrderItem item : orderItemService.findByOrderItemIds(ids)) {
                result.putIfAbsent(item.getOrderItemId(), item);
            }
        }
        return result;
    }

    private boolean hasVerticalCut(OrderItem orderItem) {
        if (orderItem == null || orderItem.getProcedureFlow() == null || orderItem.getProcedureFlow().getNodes() == null) {
            return false;
        }
        for (ProcedureFlowNode node : orderItem.getProcedureFlow().getNodes()) {
            if (node == null || SpliceProcessStrategies.findByNode(node).isEmpty()
                    || node.getParamConfigs() == null || node.getParamConfigs().isEmpty()) {
                continue;
            }
            MTOProductSpecDTO.ProcessParamConfigDTO config = node.getParamConfigs().get(0);
            if (config == null || config.getParam() == null) {
                continue;
            }
            Object param = config.getParam();
            if (param instanceof Map) {
                Object xs = ((Map<?, ?>) param).get("xs");
                if (xs instanceof List && !((List<?>) xs).isEmpty()) {
                    return true;
                }
            } else {
                Object xs = invokeGetter(param, "getXs");
                if (xs instanceof List && !((List<?>) xs).isEmpty()) {
                    return true;
                }
            }
        }
        return false;
    }

    private Object invokeGetter(Object target, String methodName) {
        if (target == null || StringUtils.isBlank(methodName)) {
            return null;
        }
        try {
            return target.getClass().getMethod(methodName).invoke(target);
        } catch (Exception ignore) {
            return null;
        }
    }

    private void applyElementAlignAndSafeDistance(NestingRequest.Element element, boolean hasBloodPiece, boolean currentPieceHasBlood) {
        if (!hasBloodPiece) {
            element.setAlign(null);
            element.setSafeDistance(null);
            return;
        }
        if (currentPieceHasBlood) {
            element.setAlign("right");
            element.setSafeDistance(30.00D);
            return;
        }
        element.setAlign(null);
        element.setSafeDistance(null);
    }

    private void validateCellSizeAgainstContainers(LayoutConfirmRequest request,
                                                   List<ProductionPiece> productionPieces,
                                                   List<TypesettingInfo> typesettingInfos,
                                                   TypesettingLayoutMode layoutMode) {
        List<LayoutConfirmRequest.ContainerInfo> configuredContainers = new ArrayList<>();
        if (request.getContainers() != null) {
            for (LayoutConfirmRequest.ContainerInfo containerInfo : request.getContainers()) {
                if (containerInfo == null || containerInfo.getWidth() == null || containerInfo.getHeight() == null) {
                    continue;
                }
                configuredContainers.add(containerInfo);
            }
        }

        if (configuredContainers.isEmpty()) {
            configuredContainers.add(new LayoutConfirmRequest.ContainerInfo(1500, 1000));
        }

        List<LayoutConfirmRequest.ContainerInfo> availableContainers = configuredContainers.stream()
                .filter(containerInfo -> canContainerFitAllCells(containerInfo, productionPieces, typesettingInfos))
                .collect(Collectors.toList());
        if (availableContainers.isEmpty()) {
            String oversizedCellId = resolveFirstOversizedCellId(configuredContainers, productionPieces, typesettingInfos);
            throw new IllegalArgumentException(oversizedCellId + "零件的尺寸大于所选规格，不能排版");
        }
        if (request.getContainers() != null) {
            request.setContainers(availableContainers);
        }

        NestingRequestRuleService nestingRequestRuleService = nestingRequestRuleServiceMap.get(resolveLayoutRuleMode(layoutMode));
        if (nestingRequestRuleService != null) {
            nestingRequestRuleService.validateBeforeBuild(request, productionPieces, typesettingInfos);
        }
    }

    private boolean canContainerFitAllCells(LayoutConfirmRequest.ContainerInfo containerInfo,
                                            List<ProductionPiece> productionPieces,
                                            List<TypesettingInfo> typesettingInfos) {
        double containerWidth = containerInfo.getWidth().doubleValue();
        double containerHeight = containerInfo.getHeight().doubleValue();
        double containerShortSide = Math.min(containerWidth, containerHeight);
        double containerLongSide = Math.max(containerWidth, containerHeight);
        return canAllProductionPiecesFitContainer(productionPieces, containerShortSide, containerLongSide)
                && canAllTypesettingInfosFitContainer(typesettingInfos, containerShortSide, containerLongSide);
    }

    private boolean canAllProductionPiecesFitContainer(List<ProductionPiece> productionPieces,
                                                       double containerShortSide,
                                                       double containerLongSide) {
        if (productionPieces == null) {
            return true;
        }
        for (ProductionPiece piece : productionPieces) {
            if (piece == null || piece.getWidth() == null || piece.getHeight() == null) {
                continue;
            }
            double pieceShortSideMm = Math.min(piece.getWidth(), piece.getHeight());
            double pieceLongSideMm = Math.max(piece.getWidth(), piece.getHeight());
            if (pieceShortSideMm > containerShortSide || pieceLongSideMm > containerLongSide) {
                return false;
            }
        }
        return true;
    }

    private boolean canAllTypesettingInfosFitContainer(List<TypesettingInfo> typesettingInfos,
                                                       double containerShortSide,
                                                       double containerLongSide) {
        if (typesettingInfos == null) {
            return true;
        }
        for (TypesettingInfo info : typesettingInfos) {
            if (info == null || info.getElement() == null
                    || info.getElement().getWidth() == null || info.getElement().getHeight() == null) {
                continue;
            }
            double typesettingShortSideMm = info.getElement().getWidth().min(info.getElement().getHeight()).doubleValue();
            double typesettingLongSideMm = info.getElement().getWidth().max(info.getElement().getHeight()).doubleValue();
            if (typesettingShortSideMm > containerShortSide || typesettingLongSideMm > containerLongSide) {
                return false;
            }
        }
        return true;
    }

    private String resolveFirstOversizedCellId(List<LayoutConfirmRequest.ContainerInfo> containers,
                                               List<ProductionPiece> productionPieces,
                                               List<TypesettingInfo> typesettingInfos) {
        if (productionPieces != null) {
            for (ProductionPiece piece : productionPieces) {
                if (piece == null || piece.getWidth() == null || piece.getHeight() == null) {
                    continue;
                }
                if (containers.stream().noneMatch(container -> canProductionPieceFitContainer(piece, container))) {
                    return StringUtils.isNotBlank(piece.getProductionPieceId()) ? piece.getProductionPieceId() : piece.getId();
                }
            }
        }
        if (typesettingInfos != null) {
            for (TypesettingInfo info : typesettingInfos) {
                if (info == null || info.getElement() == null
                        || info.getElement().getWidth() == null || info.getElement().getHeight() == null) {
                    continue;
                }
                if (containers.stream().noneMatch(container -> canTypesettingInfoFitContainer(info, container))) {
                    return StringUtils.isNotBlank(info.getTypesettingId()) ? info.getTypesettingId() : info.getId();
                }
            }
        }
        return "";
    }

    private boolean canProductionPieceFitContainer(ProductionPiece piece, LayoutConfirmRequest.ContainerInfo container) {
        double containerShortSide = Math.min(container.getWidth().doubleValue(), container.getHeight().doubleValue());
        double containerLongSide = Math.max(container.getWidth().doubleValue(), container.getHeight().doubleValue());
        double pieceShortSideMm = Math.min(piece.getWidth(), piece.getHeight());
        double pieceLongSideMm = Math.max(piece.getWidth(), piece.getHeight());
        return pieceShortSideMm <= containerShortSide && pieceLongSideMm <= containerLongSide;
    }

    private boolean canTypesettingInfoFitContainer(TypesettingInfo info, LayoutConfirmRequest.ContainerInfo container) {
        double containerShortSide = Math.min(container.getWidth().doubleValue(), container.getHeight().doubleValue());
        double containerLongSide = Math.max(container.getWidth().doubleValue(), container.getHeight().doubleValue());
        double typesettingShortSideMm = info.getElement().getWidth().min(info.getElement().getHeight()).doubleValue();
        double typesettingLongSideMm = info.getElement().getWidth().max(info.getElement().getHeight()).doubleValue();
        return typesettingShortSideMm <= containerShortSide && typesettingLongSideMm <= containerLongSide;
    }


    /**
     * 判断当前零件是否为拼接出血分片。
     *
     * <p>分片序号只用于识别拼接位置，是否出血仍以 blood 坐标为准，避免 blood.x / blood.y
     * 均为 0 的后续分片被误当作出血零件。</p>
     */
    private boolean isBleedFragment(ProductionPiece piece) {
        return piece != null && piece.getSeq() != null && piece.getSeq() > 1
                && StringUtils.isNotBlank(piece.getGroup()) && isBloodPieceByCoordinates(piece);
    }

    private boolean isBloodBasedRotationCandidate(ProductionPiece piece) {
        if (piece == null || piece.getBlood() == null) {
            return false;
        }
        if (piece.getGroup() == null || piece.getSeq() == null) {
            return false;
        }
        Integer bloodX = piece.getBlood().getX();
        Integer bloodY = piece.getBlood().getY();
        return bloodX != null && bloodY != null && bloodX == 0 && bloodY != 0;
    }

    /**
     * 是否为血位件：只要 blood.x / blood.y 至少一个非 0 即判定为血位件。
     * 说明：
     * - blood.x == 0 && blood.y == 0 不是血位件；
     * - blood.x == 0 && blood.y != 0 仅表示“需要旋转”的血位件子集。
     */
    private boolean isBloodPieceByCoordinates(ProductionPiece piece) {
        if (piece == null || piece.getBlood() == null) {
            return false;
        }
        Integer bloodX = piece.getBlood().getX();
        Integer bloodY = piece.getBlood().getY();
        if (bloodX == null || bloodY == null) {
            return false;
        }
        return bloodX != 0 || bloodY != 0;
    }

    /**
     * 确认打印：将排版数据根据状态机改为待打印状态
     *
     * @param request 确认打印请求（排版ID、可选layoutMode、deviceCode）
     * @return 操作结果
     */
    public ConfirmPrintResult confirmPrint(ConfirmPrintRequest request) {
        return confirmPrint(request, domainTypesettingService::findById);
    }

    public ConfirmPrintResult confirmResultPrint(ConfirmPrintRequest request) {
        return confirmPrint(request, typesettingResultService::findInfoById);
    }

    private ConfirmPrintResult confirmPrint(ConfirmPrintRequest request, Function<String, TypesettingInfo> findLayout) {
        if (request == null || StringUtils.isBlank(request.getId())) {
            throw new RuntimeException("排版ID不能为空");
        }
        TypesettingInfo lockInfo = findLayout.apply(request.getId());
        List<String> operationLockKeys = buildTypesettingOperationLockKeys(lockInfo, request.getId());
        String operationLockToken = acquireOperationLocks(operationLockKeys, "排版记录正在确认打印中，请勿重复确认");
        try {
            return doConfirmPrint(request, findLayout);
        } finally {
            releaseOperationLocks(operationLockKeys, operationLockToken);
        }
    }

    private ConfirmPrintResult doConfirmPrint(ConfirmPrintRequest request, Function<String, TypesettingInfo> findLayout) {
        if (request == null || StringUtils.isBlank(request.getId())) {
            throw new RuntimeException("排版ID不能为空");
        }
        if (StringUtils.isBlank(request.getDeviceCode())) {
            throw new RuntimeException("设备编号不能为空");
        }
        TypesettingInfo typesettingInfo = findLayout.apply(request.getId());
        if (typesettingInfo == null) {
            throw new RuntimeException("排版信息不存在：" + request.getId());
        }
        String workflowId = currentConfirmationWorkflowId();
        TypesettingInfo mirrorTypesettingInfo = null;
        boolean mirrorSubmitted = false;
        try {
            if (typesettingInfo instanceof TypesettingResultInfo
                    && TypesettingStatus.PENDING.getCode().equals(typesettingInfo.getStatus())) {
                return dispatchGeneratedPlate(typesettingInfo, request);
            }
            TypesettingLayoutMode layoutMode = validateConfirmation(
                    typesettingInfo, request.getLayoutMode(), request.getDeviceCode(), workflowId);
            beginConfirmation(typesettingInfo, TypesettingStatus.DISPATCH_IN_PROGRESS, workflowId);
            typesettingInfo.setLayoutMode(layoutMode.getCode());
            typesettingInfo.applyLayoutModeConfig();

            String businessId = resolveFormeBusinessId(typesettingInfo, layoutMode);
            FormeGenerationRequest formeRequest = buildConfirmFormeGenerationRequest(typesettingInfo, layoutMode, businessId);
            String formeOpRemark = "FORME_OP:PRINT:" + request.getDeviceCode();
            mirrorTypesettingInfo = resolveMirrorTypesettingInfo(typesettingInfo);
            if (!isMirrorTypesettingInfo(typesettingInfo)
                    && ProcedureFlowNodeMatcher.hasSublimationBackImageNode(typesettingInfo.getProcedureFlow())
                    && mirrorTypesettingInfo == null) {
                throw new TypesettingPreAlgorithmValidationException("热升华反面印版未能生成，无法直接下发");
            }
            FormeGenerationRequest mirrorFormeRequest = null;
            if (mirrorTypesettingInfo != null) {
                if (mirrorTypesettingInfo.getElement() != null && StringUtils.isNotBlank(mirrorTypesettingInfo.getElement().getNestedMirrorSvg())) {
                    mirrorTypesettingInfo.getElement().setNestedSvg(mirrorTypesettingInfo.getElement().getNestedMirrorSvg());
                }
                mirrorTypesettingInfo.setDeviceCode(request.getDeviceCode());
                mirrorTypesettingInfo.setStatus(TypesettingStatus.DISPATCH_IN_PROGRESS.getCode());
                ManufacturerDeviceCfg mirrorDeviceCfg = findDeviceCfgByDeviceCode(typesettingInfo.getManufacturerMetaId(), request.getDeviceCode());
                mirrorTypesettingInfo.setDeviceName(mirrorDeviceCfg.getDeviceName());
                ensureMirrorTypesettingExists(mirrorTypesettingInfo, workflowId);
                mirrorFormeRequest = buildConfirmFormeGenerationRequest(
                        mirrorTypesettingInfo,
                        TypesettingLayoutMode.fromCode(mirrorTypesettingInfo.getLayoutMode()),
                        resolveMirrorFormeBusinessId(mirrorTypesettingInfo, businessId)
                );
            }

            ManufacturerDeviceCfg deviceCfg = findDeviceCfgByDeviceCode(typesettingInfo.getManufacturerMetaId(), request.getDeviceCode());
            typesettingInfo.setStatus(TypesettingStatus.DISPATCH_IN_PROGRESS.getCode());
            typesettingInfo.setDeviceCode(request.getDeviceCode());
            typesettingInfo.setDeviceName(deviceCfg.getDeviceName());
            if (mirrorFormeRequest != null) {
                submitConfirmationForme(mirrorTypesettingInfo, mirrorFormeRequest, formeOpRemark);
                mirrorSubmitted = true;
            }
            submitConfirmationForme(typesettingInfo, formeRequest, formeOpRemark);

            ConfirmPrintResult result = new ConfirmPrintResult();
            result.setSuccess(true);
            result.setMessage("确认打印任务已提交，等待回调");
            return result;
        } catch (TypesettingPreAlgorithmValidationException e) {
            restoreConfirmationAfterFailure(typesettingInfo, workflowId, e.getMessage());
            if (!mirrorSubmitted) {
                restoreConfirmationAfterFailure(mirrorTypesettingInfo, workflowId, e.getMessage());
            }
            ConfirmPrintResult result = new ConfirmPrintResult();
            result.setSuccess(false);
            result.setMessage(e.getMessage());
            return result;
        } catch (Exception e) {
            String failureReason = "确认打印处理失败：" + resolveExceptionMessage(e);
            log.error(failureReason, e);
            restoreConfirmationAfterFailure(typesettingInfo, workflowId, failureReason);
            if (!mirrorSubmitted) {
                restoreConfirmationAfterFailure(mirrorTypesettingInfo, workflowId, failureReason);
            }
            ConfirmPrintResult result = new ConfirmPrintResult();
            result.setSuccess(false);
            result.setMessage(failureReason);
            return result;
        }
    }

    private ConfirmPrintResult dispatchGeneratedPlate(TypesettingInfo plate, ConfirmPrintRequest request) {
        ManufacturerDeviceCfg device = validateGeneratedPlateDispatch(plate, request);
        plate.setDeviceCode(request.getDeviceCode());
        plate.setDeviceName(device.getDeviceName());
        PrintHandoff handoff = preparePrintHandoff(plate, request.getDeviceCode(), false);
        plate.setStatus(PrintingPlateStatus.DISPATCHING.getCode());
        domainTypesettingService.updateTypesetting(plate);
        try {
            executePrintHandoff(plate, handoff);
        } catch (Exception e) {
            markTypesettingFailed(plate, printHandoffFailure(resolveExceptionMessage(e)));
            throw e;
        }
        ConfirmPrintResult result = new ConfirmPrintResult();
        result.setSuccess(true);
        result.setMessage("印版已下发，等待打印");
        return result;
    }

    private ManufacturerDeviceCfg validateGeneratedPlateDispatch(TypesettingInfo plate, ConfirmPrintRequest request) {
        if (plate.getLeaveQuantity() == null || plate.getLeaveQuantity() <= 0) {
            throw new TypesettingPreAlgorithmValidationException("印版剩余数量不足，无法下发");
        }
        if (StringUtils.isNotBlank(request.getLayoutMode()) && !request.getLayoutMode().equals(plate.getLayoutMode())) {
            throw new TypesettingPreAlgorithmValidationException("已生成印版须按原排版方式下发");
        }
        ManufacturerDeviceCfg device;
        try {
            device = findDeviceCfgByDeviceCode(plate.getManufacturerMetaId(), request.getDeviceCode());
        } catch (RuntimeException e) {
            throw new TypesettingPreAlgorithmValidationException(e.getMessage(), e);
        }
        if (StringUtils.isBlank(device.getDeviceInfoId())) {
            throw new TypesettingPreAlgorithmValidationException("设备编号未绑定设备信息：" + request.getDeviceCode());
        }
        return device;
    }

    private void validateConfirmPrintPreconditions(TypesettingInfo typesettingInfo) {
        try {
            validateConfirmPrintForDoubleSideMirror(typesettingInfo);
            if (!isMirrorTypesettingInfo(typesettingInfo)
                    && ProcedureFlowNodeMatcher.hasSublimationBackImageNode(typesettingInfo.getProcedureFlow())
                    && (typesettingInfo.getElement() == null
                    || StringUtils.isBlank(typesettingInfo.getElement().getNestedMirrorSvg()))) {
                throw new IllegalArgumentException("热升华印版缺少反面排版文件，无法直接下发");
            }
        } catch (RuntimeException e) {
            throw new TypesettingPreAlgorithmValidationException(e.getMessage(), e);
        }
    }

    private void validateConfirmPrintForDoubleSideMirror(TypesettingInfo typesettingInfo) {
        if (typesettingInfo == null) {
            return;
        }
        if (isSublimationTypesetting(typesettingInfo)) {
            return;
        }
        boolean hasDoubleSideMirrorProcedure = ProcedureFlowNodeMatcher.hasDoubleSideMountingNode(typesettingInfo.getProcedureFlow())
                || containsDoubleSideMirrorKeyword(typesettingInfo.getProcessingFlow());
        if (!hasDoubleSideMirrorProcedure || !isAllPartCompositionTypesetting(typesettingInfo)) {
            return;
        }
        throw new RuntimeException("该印版存在反面文件，需要先确认，不能直接下发");
    }

    private boolean containsDoubleSideMirrorKeyword(String processingFlow) {
        return StringUtils.isNotBlank(processingFlow)
                && ProcedureFlowNodeMatcher.containsDoubleSideMountingKeyword(processingFlow);
    }

    private boolean isSublimationTypesetting(TypesettingInfo info) {
        return info != null && (ProcedureFlowNodeMatcher.hasSublimationNode(info.getProcedureFlow())
                || (StringUtils.isNotBlank(info.getProcessingFlow()) && info.getProcessingFlow().contains("热升华")));
    }

    private boolean isAllPartCompositionTypesetting(TypesettingInfo typesettingInfo) {
        if (CollectionUtils.isEmpty(typesettingInfo.getTypesettingCells())) {
            return true;
        }
        return typesettingInfo.getTypesettingCells().stream()
                .filter(Objects::nonNull)
                .noneMatch(cell -> TypesettingSourceType.TYPESETTING.getCode().equals(cell.getSourceType()));
    }

    public LayoutConfirmResult batchConfirmLayout(BatchConfirmLayoutRequest request) {
        if (request == null || request.getTypesettingInfos() == null || request.getTypesettingInfos().isEmpty()) {
            throw new IllegalArgumentException("批量确认排版参数不能为空");
        }
        List<String> failures = new ArrayList<>();
        for (TypesettingInfo info : request.getTypesettingInfos()) {
            LayoutConfirmResult result = confirmLayout(info);
            if (!result.isSuccess()) failures.add(result.getMessage());
        }
        if (!failures.isEmpty()) return LayoutConfirmResult.failed(String.join("；", failures));
        LayoutConfirmResult ok = new LayoutConfirmResult();
        ok.setSuccess(true);
        ok.setMessage("批量确认排版任务已提交");
        return ok;
    }

    /**
     * 重新提交仍在确认或下发中的印版生成任务，兼容旧的 confirmed 记录。
     * 每条记录按库内 remark 保留原操作类型（确认排版或确认打印），回调仍按原链路完成落库。
     */
    public RetryFormeGenerationResult retryAllConfirmedFormeGeneration(RetryConfirmedFormeRequest retryRequest) {
        if (retryRequest == null) {
            throw new IllegalArgumentException("重试印版生成参数不能为空");
        }
        List<TypesettingInfo> retryTypesettings = domainTypesettingService.findAllByStatusesAndCreateTime(
                FORME_RETRY_STATUSES, retryRequest.getStartTime(), retryRequest.getEndTime());
        RetryFormeGenerationResult result = new RetryFormeGenerationResult();
        if (retryTypesettings == null) {
            retryTypesettings = Collections.emptyList();
        }
        result.setTotal(retryTypesettings.size());
        for (TypesettingInfo snapshot : retryTypesettings) {
            String recordId = snapshot == null ? null : snapshot.getId();
            try {
                FormeRetrySubmission submission = prepareConfirmedFormeRetry(recordId);
                if (submission == null) {
                    result.setSkipped(result.getSkipped() + 1);
                    continue;
                }
                algorithmCoreApiService.generateFormeAsync(submission.requestJson(), submission.callbackUrl());
                result.setSubmitted(result.getSubmitted() + 1);
            } catch (Exception ex) {
                result.setFailed(result.getFailed() + 1);
                result.getFailures().add(new RetryFormeGenerationResult.Failure(
                        recordId, resolveExceptionMessage(ex)));
                log.error("重新提交印版生成任务失败，recordId={}", recordId, ex);
            }
        }
        return result;
    }

    private FormeRetrySubmission prepareConfirmedFormeRetry(String recordId) {
        if (StringUtils.isBlank(recordId)) {
            throw new IllegalArgumentException("印版记录ID不能为空");
        }
        TypesettingInfo lockInfo = domainTypesettingService.findById(recordId);
        List<String> lockKeys = buildTypesettingOperationLockKeys(lockInfo, recordId);
        String lockToken = acquireOperationLocks(lockKeys, "印版记录正在处理中，请稍后重试");
        try {
            TypesettingInfo latest = domainTypesettingService.findById(recordId);
            if (latest == null || FORME_RETRY_STATUSES.stream()
                    .noneMatch(status -> status.getCode().equals(latest.getStatus()))) {
                return null;
            }
            String remark = StringUtils.trimToEmpty(latest.getRemark());
            if (!"FORME_OP:LAYOUT".equals(remark) && !remark.startsWith("FORME_OP:PRINT:")) {
                if (latest.getConfirmationWorkflowId() != null) {
                    return null;
                }
                throw new IllegalStateException(latest.getStatus() + " 印版缺少有效的生成操作标记，remark=" + latest.getRemark());
            }
            if (latest.getElement() == null || StringUtils.isBlank(latest.getElement().getNestedSvg())) {
                throw new IllegalStateException("印版缺少 nestedSvg，无法重新生成");
            }
            TypesettingLayoutMode layoutMode = TypesettingLayoutMode.fromCode(latest.getLayoutMode());
            latest.applyLayoutModeConfig();
            String businessId = isMirrorTypesettingInfo(latest)
                    ? resolveMirrorFormeBusinessId(latest, resolveFormeBusinessId(latest, layoutMode))
                    : resolveFormeBusinessId(latest, layoutMode);
            FormeGenerationRequest request = buildConfirmFormeGenerationRequest(latest, layoutMode, businessId);
            // 构建器可能重新生成码图、marks 和扩边尺寸，必须先持久化，确保随后回调及打印任务使用同一份元数据。
            mergeExistingMarksBeforeUpdate(latest);
            domainTypesettingService.updateTypesetting(latest);
            return new FormeRetrySubmission(
                    JSON.toJSONString(request), request.getCallbackConfig().getCallbackUrl());
        } finally {
            releaseOperationLocks(lockKeys, lockToken);
        }
    }

    private record FormeRetrySubmission(String requestJson, String callbackUrl) {
    }

    /**
     * confirmLayout、confirmPrint 和补偿重试共用同一参数组装入口，避免三条链路生成不同的印版请求。
     */
    private FormeGenerationRequest buildConfirmFormeGenerationRequest(TypesettingInfo typesettingInfo,
                                                                      TypesettingLayoutMode layoutMode,
                                                                      String businessId) {
        FormeGenerationRequest request = buildFormeGenerationRequest(typesettingInfo, layoutMode, businessId);
        if (layoutMode != TypesettingLayoutMode.LARGE_VISION_LAYOUT && request != null && request.getForme() != null) {
            mergeAnchorPointMarks(typesettingInfo, request.getForme().getAnchorPoints());
        }
        return request;
    }

    public ConfirmPrintResult batchConfirmPrint(BatchConfirmPrintRequest request) {
        if (request == null || request.getRequests() == null || request.getRequests().isEmpty()) {
            throw new RuntimeException("批量确认打印参数不能为空");
        }
        List<String> failures = new ArrayList<>();
        for (ConfirmPrintRequest item : request.getRequests()) {
            ConfirmPrintResult response = confirmPrint(item);
            if (!response.isSuccess()) failures.add(response.getMessage());
        }
        ConfirmPrintResult result = new ConfirmPrintResult();
        result.setSuccess(failures.isEmpty());
        result.setMessage(failures.isEmpty() ? "批量确认打印任务已提交" : String.join("；", failures));
        return result;
    }

    public GangedFormeTask submitGangedForme(String manufacturerMetaId, GangedFormeInput input) {
        return enqueueRemainderForme(manufacturerMetaId, input);
    }

    public GangedFormeTask submitDirectForme(String manufacturerMetaId, String sourceId, String svgUrl) {
        // 沿用工作流的来源占用字段。执行时从来源记录读取原图和尺寸。
        var input = new GangedFormeInput();
        input.setSvgUrl(svgUrl);
        input.setSections(List.of(new GangedFormeInput.Section(sourceId, sourceId, BigDecimal.ZERO, null)));
        return enqueueRemainderForme(manufacturerMetaId, input);
    }

    private GangedFormeTask enqueueRemainderForme(String manufacturerMetaId, GangedFormeInput input) {
        // 任务独立编号，避免准备阶段失败后下一轮批处理命中已失败的工作流。
        String taskId = UUID.randomUUID().toString();
        String recordId = input.getTemplateResultId() == null ? taskId : PrintSource.REPRINT_PREFIX + taskId;
        String batchId = resultLayoutId(recordId);
        if (input.getSections().size() == 1) {
            recordId = input.getSections().getFirst().getSourceResultId();
            if (input.getTemplateResultId() != null) {
                batchId = resultLayoutId(recordId);
            } else {
                var source = typesettingResultService.findResultInfoById(recordId);
                validateDirectSource(source, manufacturerMetaId);
                batchId = source.getTypesettingId();
            }
        }
        var job = graphicsWorkflowService.submit(GraphicsWorkflowService.NORMALIZED_FORME,
                Map.of("id", recordId, "manufacturerMetaId", manufacturerMetaId, "ganging", input),
                "ganged-forme:" + taskId);
        return new GangedFormeTask(recordId, batchId, job.id(), input.getSvgUrl());
    }

    public record GangedFormeTask(String recordId, String typesettingId, String graphicsTaskId, String svgUrl) {
    }

    /** 单来源推进原记录，多来源生成合版记录，两者沿用规范化制版回调。 */
    public void generateGangedForme(String recordId, String manufacturerMetaId, GangedFormeInput input) {
        if (input.getTotalQuantity() != null) {
            generateQuantityFormes(recordId, manufacturerMetaId, input);
            return;
        }
        TypesettingResultInfo existing = typesettingResultService.findResultInfoById(recordId);
        // 兼容旧队列里的随机 ID。已落库的历史拼版仍按原 ID 重试。
        if (input.getSections().size() == 1 && (existing == null || CollectionUtils.isEmpty(existing.getGangedSections()))) {
            String sourceId = input.getSections().getFirst().getSourceResultId();
            if (existing != null && !Objects.equals(sourceId, recordId)) {
                throw new IllegalArgumentException("单张残版任务与来源不匹配");
            }
            var source = existing == null ? typesettingResultService.findResultInfoById(sourceId) : existing;
            validateDirectSource(source, manufacturerMetaId);
            if (TypesettingResultStatus.PENDING_GANGING.getCode().equals(source.getStatus())) {
                var sources = typesettingResultService.findGangingSourceInfos(manufacturerMetaId, List.of(sourceId));
                source = sources.getFirst();
                directFormeInput(source, new Date());
                typesettingResultService.packPendingSingles(sources,
                        () -> packagingBoxService.findActiveByHeight(manufacturerMetaId, BoardPacking.SINGLE_BOX_HEIGHT_MM));
                typesettingResultService.prepareDirectForme(source, resolveParcelNumber(source));
            }
            generateNormalizedForme(sourceId);
            return;
        }
        if (existing == null) {
            createGangedFormeResult(recordId, manufacturerMetaId, input);
        } else if (!Objects.equals(manufacturerMetaId, existing.getManufacturerMetaId())
                || CollectionUtils.isEmpty(existing.getGangedSections())) {
            throw new IllegalArgumentException("找不到本工厂的拼版结果：" + recordId);
        }
        generateNormalizedForme(recordId);
    }

    /** 先保存整组预期成员再提交任一面，支持回调乱序及只重试未成功的印版。 */
    private void generateQuantityFormes(String recordId, String factory, GangedFormeInput input) {
        String sourceId = input.getSections().getFirst().getSourceResultId();
        var source = typesettingResultService.findResultInfoById(sourceId);
        boolean createCopy = source == null && input.getTemplateResultId() != null;
        if (createCopy) {
            source = typesettingResultService.quantityTemplate(input.getTemplateResultId(), factory);
        }
        validateDirectSource(source, factory);
        boolean pending = !createCopy && TypesettingResultStatus.PENDING_GANGING.getCode().equals(source.getStatus());
        if (pending) {
            source = typesettingResultService.findGangingSourceInfos(factory, List.of(sourceId)).getFirst();
        }
        var element = source.getElement();
        if (element == null || StringUtils.isBlank(element.getNestedSvg()) || !isPositiveDimension(element.getWidth())) {
            throw new IllegalArgumentException("来源残版图纸无效：" + sourceId);
        }
        var plan = input.getTargetHeightMm() == null
                ? QuantityGangingPlan.legacy(element.getHeight(), input.getTotalQuantity())
                : QuantityGangingPlan.of(element.getHeight(), input.getTotalQuantity(), input.getTargetHeightMm());
        boolean ganged = plan.capacity() > 1 && plan.sheetQuantity() > 0;
        int directQuantity = ganged ? plan.directQuantity() : input.getTotalQuantity();
        int count = ganged ? plan.capacity() : 1;
        boolean reusesSourceId = sourceId.equals(recordId);
        if (input.getSections().size() != count || reusesSourceId != (count == 1)
                || input.getSections().stream().anyMatch(section -> !sourceId.equals(section.getSourceResultId()))
                || element.getWidth().compareTo(input.getWidthMm()) != 0
                || element.getHeight().multiply(BigDecimal.valueOf(count)).compareTo(input.getHeightMm()) != 0) {
            throw new IllegalArgumentException("按量拼版任务与来源不一致：" + sourceId);
        }
        List<String> fronts = ganged && directQuantity > 0 ? List.of(recordId, sourceId) : List.of(recordId);
        List<String> plateIds = hasMirrorSvg(source)
                ? fronts.stream().flatMap(id -> Stream.of(id, PrintSource.mirrorId(id))).toList() : fronts;
        if (createCopy) {
            // 仅复制原图与生产资料，避免沿用历史制版文件、工作流和印版主键。
            var copy = new TypesettingResultInfo();
            BeanUtils.copyProperties(source, copy, "element", "marks", "normalizedLabels", "confirmationWorkflowId",
                    "confirmationPreviousStatus", "remark", "createTime", "updateTime", "pendingGangingSince");
            var drawing = new TypesettingElement();
            BeanUtils.copyProperties(element, drawing, "json", "formeSvg", "plt");
            copy.setElement(drawing);
            copy.setId(sourceId);
            copy.setTypesettingId(resultLayoutId(sourceId));
            copy.setQuantity(directQuantity);
            copy.setLeaveQuantity(directQuantity);
            copy.setQuantityGroupPlateIds(plateIds);
            copy.setStatus((directQuantity > 0 ? TypesettingResultStatus.PENDING_FORME
                    : TypesettingResultStatus.CONFIRMED).getCode());
            if (copy.getParcelNumber() == null) {
                copy.setParcelNumber(typesettingSequencePoolService.nextSequence(factory,
                        TypesettingSequenceUsageType.NORMALIZED_PARCEL_NUMBER));
            }
            if (BoardPacking.isSingleRemainder(copy) && copy.getBoardParcel() == null) {
                var packing = BoardPacking.planSingleRemainder(copy,
                        packagingBoxService.findActiveByHeight(factory, BoardPacking.SINGLE_BOX_HEIGHT_MM));
                copy.setBoardParcel(packing.parcel());
                copy.setBackFold(packing.items().getFirst().fold());
            }
            typesettingResultService.add(copy);
            source = copy;
        }
        if (!pending && (!plateIds.equals(source.getQuantityGroupPlateIds())
                || !Objects.equals(source.getQuantity(), directQuantity))) {
            throw new IllegalStateException("来源残版已用于其他制版任务：" + sourceId);
        }
        if (pending) {
            typesettingResultService.packPendingSingles(List.of(source),
                    () -> packagingBoxService.findActiveByHeight(factory, BoardPacking.SINGLE_BOX_HEIGHT_MM));
            source.setParcelNumber(resolveParcelNumber(source));
        }
        if (ganged) {
            var existing = typesettingResultService.findResultInfoById(recordId);
            if (existing == null) {
                saveGangedFormeResult(recordId, factory, input, Collections.nCopies(count, source),
                        plan.sheetQuantity(), plateIds);
            } else if (!factory.equals(existing.getManufacturerMetaId())
                    || !plateIds.equals(existing.getQuantityGroupPlateIds())
                    || !Objects.equals(existing.getQuantity(), plan.sheetQuantity())
                    || CollectionUtils.isEmpty(existing.getGangedSections())
                    || !sourceId.equals(existing.getGangedSections().getFirst().sourceResultId())) {
                throw new IllegalStateException("按量拼版结果与任务不匹配：" + recordId);
            }
        }
        if (pending && directQuantity > 0) {
            typesettingResultService.prepareQuantityDirectForme(source, source.getParcelNumber(),
                    directQuantity, plateIds);
        }
        fronts.forEach(this::generateNormalizedForme);
    }

    private int resolveParcelNumber(TypesettingResultInfo source) {
        if (source.getParcelNumber() != null) {
            return source.getParcelNumber();
        }
        return typesettingResultService.resolveGangingParcelNumber(source,
                () -> typesettingSequencePoolService.nextSequence(
                        source.getManufacturerMetaId(), TypesettingSequenceUsageType.NORMALIZED_PARCEL_NUMBER));
    }

    private static void validateDirectSource(TypesettingResultInfo source, String factory) {
        if (source == null || !Objects.equals(factory, source.getManufacturerMetaId())
                || !REMAINDER_BOARD.equals(source.getBoardType()) || StringUtils.isBlank(source.getOrderId())
                || !TypesettingLayoutMode.NORMALIZED_SHAPED_TYPESETTING.getCode().equals(source.getLayoutMode())
                || PrintSource.isMirror(source.getId(), source.getTypesettingId())
                || !CollectionUtils.isEmpty(source.getGangedSections())) {
            throw new IllegalArgumentException("找不到本工厂可直接制版的来源残版");
        }
    }

    private void createGangedFormeResult(String recordId, String manufacturerMetaId, GangedFormeInput input) {
        List<String> sourceIds = input.getSections().stream().map(GangedFormeInput.Section::getSourceResultId).toList();
        if (sourceIds.isEmpty() || new HashSet<>(sourceIds).size() != sourceIds.size()) {
            throw new IllegalArgumentException("制版来源残版不能为空或重复");
        }
        List<TypesettingResultInfo> sources = typesettingResultService.findGangingSourceInfos(manufacturerMetaId, sourceIds);
        saveGangedFormeResult(recordId, manufacturerMetaId, input, sources, 1, null);
    }

    private void saveGangedFormeResult(String recordId, String manufacturerMetaId, GangedFormeInput input,
                                       List<TypesettingResultInfo> sources, int quantity, List<String> plateIds) {
        resolveGangedFormeKnife(sources);
        for (TypesettingResultInfo source : sources) {
            if (StringUtils.isBlank(source.getOrderId())) {
                throw new IllegalArgumentException("来源残版缺少订单号：" + source.getId());
            }
        }
        TypesettingResultInfo first = sources.getFirst();
        TypesettingResultInfo result = new TypesettingResultInfo();
        result.setId(recordId);
        result.setTypesettingId(resultLayoutId(recordId));
        result.setManufacturerMetaId(manufacturerMetaId);
        result.setStatus(TypesettingResultStatus.PENDING_FORME.getCode());
        result.setTemplateCode("1/1");
        result.setSingleBoard(false);
        result.setBoardType(input.getTargetHeightMm() != null || isNormalizedFullHeight(input.getHeightMm())
                ? FULL_BOARD : REMAINDER_BOARD);
        result.setLayoutMode(TypesettingLayoutMode.NORMALIZED_SHAPED_TYPESETTING.getCode());
        result.applyLayoutModeConfig();
        result.setQuantity(quantity);
        result.setLeaveQuantity(quantity);
        result.setQuantityGroupPlateIds(plateIds);
        if (input.getTargetHeightMm() != null) {
            result.setRequestedCopies(input.getTotalQuantity());
        }
        result.setMaterialConfig(first.getMaterialConfig());
        result.setMaterialConfigs(first.getMaterialConfigs());
        result.setIsUrgent(sources.stream().anyMatch(source -> Boolean.TRUE.equals(source.getIsUrgent())));
        result.setHaveBlood(sources.stream().anyMatch(source -> Boolean.TRUE.equals(source.getHaveBlood())));
        result.setProcedureFlow(validateAndBuildCommonProcedureFlow(List.of(), new ArrayList<>(sources)));
        if (sources.stream().allMatch(source -> Objects.equals(first.getOrderId(), source.getOrderId()))) {
            result.setOrderId(first.getOrderId());
        }

        TypesettingElement element = new TypesettingElement();
        element.setNestedSvg(input.getSvgUrl());
        element.setNestedMirrorSvg(input.getMirrorSvgUrl());
        element.setWidth(input.getWidthMm());
        element.setHeight(input.getHeightMm());
        result.setElement(element);

        if (plateIds == null) {
            // 按量拼版已在展开重复分段前为唯一来源选箱、领号。
            typesettingResultService.packPendingSingles(sources,
                    () -> packagingBoxService.findActiveByHeight(manufacturerMetaId, BoardPacking.SINGLE_BOX_HEIGHT_MM));
        }
        List<TypesettingSourceCell> cells = new ArrayList<>(sources.size());
        List<GangedFormeSection> sections = new ArrayList<>(sources.size());
        for (int i = 0; i < sources.size(); i++) {
            TypesettingResultInfo source = sources.get(i);
            GangedFormeInput.Section section = input.getSections().get(i);
            int parcelNumber = resolveParcelNumber(source);
            sections.add(new GangedFormeSection(source.getId(), section.getSvgGroupId(), section.getTopMm(),
                    section.getHeightMm(), source.getOrderId(), parcelNumber, source.getTemplateCode(), source.getBoardParcel()));
            TypesettingSourceCell cell = new TypesettingSourceCell();
            cell.setSourceType(TypesettingSourceType.TYPESETTING.getCode());
            cell.setSourceId(source.getId());
            cell.setQuantity(1);
            cells.add(cell);
        }
        result.setGangedSections(sections);
        result.setMirrorSections(mirrorSections(input, sources, sections));
        result.setTypesettingCells(cells);
        try {
            typesettingResultService.add(result);
        } catch (DuplicateKeyException ex) {
            throw new IllegalStateException("来源残版已被其他拼版结果占用", ex);
        }
    }

    // 单来源直接制版。即使旧任务携带扩大的画布，也只使用数据库中的原图和原始尺寸。
    static GangedFormeInput directFormeInput(TypesettingResultInfo source, Date now) {
        var element = source.getElement();
        if (element == null || StringUtils.isBlank(element.getNestedSvg())
                || element.getWidth() == null || element.getWidth().signum() <= 0
                || !TypesettingResult.readyForDirectForme(element.getHeight(), source.getPendingGangingSince(),
                        source.getCreateTime(), now)) {
            throw new IllegalArgumentException("来源残版尚未超时或图纸尺寸无效：" + source.getId());
        }
        var sections = List.of(new GangedFormeInput.Section(source.getId(), source.getId(),
                BigDecimal.ZERO, element.getHeight()));
        return new GangedFormeInput(element.getNestedSvg(), element.getWidth(), element.getHeight(), sections,
                element.getNestedMirrorSvg(), hasMirrorSvg(source) ? sections : null);
    }

    static List<GangedFormeSection> mirrorSections(GangedFormeInput input, List<TypesettingResultInfo> sources,
                                                   List<GangedFormeSection> front) {
        boolean required = sources.stream().anyMatch(AppTypesettingService::hasMirrorSvg);
        if (!required && StringUtils.isBlank(input.getMirrorSvgUrl())) {
            return null;
        }
        if (!required || StringUtils.isBlank(input.getMirrorSvgUrl()) || input.getMirrorSections() == null
                || input.getMirrorSections().size() != front.size()) {
            throw new IllegalArgumentException("拼版反面 SVG 或来源分段不完整");
        }
        List<GangedFormeSection> back = new ArrayList<>();
        for (int i = 0; i < front.size(); i++) {
            var section = front.get(i);
            var mirror = input.getMirrorSections().get(i);
            if (!section.sourceResultId().equals(mirror.getSourceResultId())) {
                throw new IllegalArgumentException("正反拼版来源顺序不一致");
            }
            // 单面占位只保留在 SVG 中，不为它下发工件、开背线或标签。
            if (hasMirrorSvg(sources.get(i))) {
                back.add(new GangedFormeSection(section.sourceResultId(), mirror.getSvgGroupId(), mirror.getTopMm(),
                        mirror.getHeightMm(), section.orderId(), section.parcelNumber(), section.templateCode(),
                        section.boardParcel()));
            }
        }
        return back;
    }

    private static boolean hasMirrorSvg(TypesettingResultInfo board) {
        return board.getElement() != null && StringUtils.isNotBlank(board.getElement().getNestedMirrorSvg());
    }

    private static List<GangedFormeSection> formeSections(TypesettingResultInfo board) {
        return PrintSource.isMirror(board.getId(), null) ? board.getMirrorSections() : board.getGangedSections();
    }

    private String resolveGangedFormeKnife(List<TypesettingResultInfo> sources) {
        List<String> knives = sources.stream().map(this::resolveFormeKnife).distinct().toList();
        if (knives.size() != 1) {
            throw new IllegalArgumentException("同一印版的来源残版必须采用相同的刀线类型");
        }
        return knives.getFirst();
    }

    /** 在图形工作流中生成标签，并提交规范化制版。 */
    public void generateNormalizedForme(String recordId) {
        List<String> lockKeys = List.of(buildTypesettingOperationLockKey(recordId));
        String lockToken = acquireOperationLocks(lockKeys, "规范化制版正在处理中");
        try {
            TypesettingResultInfo result = typesettingResultService.findResultInfoById(recordId);
            boolean ganged = result != null && !CollectionUtils.isEmpty(result.getGangedSections());
            boolean direct = result != null && REMAINDER_BOARD.equals(result.getBoardType())
                    && (TypesettingResultStatus.PENDING_FORME.getCode().equals(result.getStatus())
                    || TypesettingResultStatus.CONFIRM_IN_PROGRESS.getCode().equals(result.getStatus())
                    || TypesettingResultStatus.COMPLETED.getCode().equals(result.getStatus()));
            if (result == null || !TypesettingLayoutMode.NORMALIZED_SHAPED_TYPESETTING.getCode().equals(result.getLayoutMode())
                    || (!ganged && (StringUtils.isBlank(result.getOrderId()) || !(FULL_BOARD.equals(result.getBoardType()) || direct)))) {
                throw new IllegalArgumentException("找不到可制版的规范化排版结果：" + recordId);
            }
            if (PrintSource.isMirror(recordId, null)) {
                throw new IllegalArgumentException("规范化反面由正面任务统一提交");
            }
            // 先创建配对记录再提交，回调可能在另一面提交前到达。重试只补待制版的一面。
            TypesettingResultInfo mirror = null;
            if (hasMirrorSvg(result)) {
                mirror = typesettingResultService.findResultInfoById(PrintSource.mirrorId(recordId));
                if (mirror == null) {
                    mirror = typesettingResultService.add(newNormalizedMirror(result));
                }
            }
            String pending = TypesettingResultStatus.PENDING_FORME.getCode();
            if (!pending.equals(result.getStatus()) && (mirror == null || !pending.equals(mirror.getStatus()))) {
                return;
            }
            // 同一印版正反面共用一次物流查询。混单拼版按来源订单决定是否下发 SP12。
            List<String> orderIds = ganged ? result.getGangedSections().stream()
                    .map(GangedFormeSection::orderId).filter(StringUtils::isNotBlank).distinct().toList()
                    : List.of(result.getOrderId());
            Set<String> withoutFolds = NormalizedBackSlot.ordersWithoutFolds(result.getManufacturerMetaId(),
                    orderInfoService.findByOrderIds(orderIds));
            // 反面分段省略了单面残版的透明占位。两面切框都必须使用正面的完整分段。
            List<GangedFormeSection> borderSections = ganged ? result.getGangedSections() : List.of();
            submitNormalizedSide(result, null, withoutFolds, borderSections);
            if (mirror != null) {
                submitNormalizedSide(mirror, result.getNormalizedLabels(), withoutFolds, borderSections);
            }
        } finally {
            releaseOperationLocks(lockKeys, lockToken);
        }
    }

    static TypesettingResultInfo newNormalizedMirror(TypesettingResultInfo front) {
        TypesettingResultInfo mirror = new TypesettingResultInfo();
        BeanUtils.copyProperties(front, mirror, "element", "marks", "normalizedLabels", "gangedSections", "confirmationWorkflowId",
                "confirmationPreviousStatus", "remark", "createTime", "updateTime");
        mirror.setId(PrintSource.mirrorId(front.getId()));
        mirror.setTypesettingId(PrintSource.mirrorId(front.getTypesettingId()));
        mirror.setStatus(TypesettingResultStatus.PENDING_FORME.getCode());
        TypesettingElement element = new TypesettingElement();
        BeanUtils.copyProperties(front.getElement(), element, "nestedMirrorSvg", "json", "formeSvg", "plt");
        element.setNestedSvg(front.getElement().getNestedMirrorSvg());
        mirror.setElement(element);
        if (!CollectionUtils.isEmpty(front.getGangedSections())) {
            if (CollectionUtils.isEmpty(front.getMirrorSections())) {
                throw new IllegalArgumentException("反面拼版缺少有效分段");
            }
            Set<String> sources = front.getMirrorSections().stream()
                    .map(GangedFormeSection::sourceResultId).collect(Collectors.toSet());
            mirror.setTypesettingCells(front.getTypesettingCells().stream()
                    .filter(cell -> sources.contains(cell.getSourceId())).toList());
        } else if (!CollectionUtils.isEmpty(front.getTypesettingCells())) {
            mirror.setTypesettingCells(front.getTypesettingCells().stream()
                    .filter(cell -> !Boolean.FALSE.equals(cell.getMirrorRequired())).toList());
        }
        return mirror;
    }

    private void submitNormalizedSide(TypesettingResultInfo result, Map<String, NormalizedLabel> frontLabels,
                                      Set<String> withoutFolds, List<GangedFormeSection> borderSections) {
        String recordId = result.getId();
        boolean ganged = !CollectionUtils.isEmpty(formeSections(result));
        if (!TypesettingResultStatus.PENDING_FORME.getCode().equals(result.getStatus())) {
            log.info("跳过已提交或已处理的规范化制版任务，resultId={}, status={}", recordId, result.getStatus());
            return;
        }
        String workflowId = currentConfirmationWorkflowId();
        beginConfirmation(result, TypesettingStatus.CONFIRM_IN_PROGRESS, workflowId);
        try {
            NormalizedFormeGenerationRequest request = buildNormalizedFormeGenerationRequest(
                    result, frontLabels, withoutFolds, borderSections);
            Map<String, String> marks = result.getMarks() == null ? new LinkedHashMap<>() : new LinkedHashMap<>(result.getMarks());
            List<FormeGenerationRequest.Mark> generated = request.getForme().getMarks();
            if (ganged) {
                // 重试时清理旧版按 SVG 组 ID 保存的标签，不影响其他标记。
                marks.keySet().removeIf(key -> key.startsWith("ganging:"));
                for (int i = 0; i < generated.size(); i++) {
                    // 不同来源可以有相同的 SVG 组件 ID，标签按来源残版保存。
                    marks.put(result.gangingMarkKey(formeSections(result).get(i), i), generated.get(i).getImg());
                }
            } else {
                marks.put("elementF", generated.getFirst().getImg());
            }
            result.setMarks(marks);
            mergeAnchorPointMarks(result, request.getForme().getAnchorPoints());
            result.setRemark(NORMALIZED_FORME_OPERATION);
            domainTypesettingService.updateTypesetting(result);
            FormeGenerationResponse admission = algorithmCoreApiService.generateNormalizedFormeAsync(request);
            if (admission != null && ("error".equalsIgnoreCase(admission.getStatus())
                    || "failed".equalsIgnoreCase(admission.getStatus()))) {
                throw new IllegalStateException(StringUtils.defaultIfBlank(admission.getError(), "规范化制版算法拒绝任务"));
            }
            log.info("规范化制版任务已提交，typesettingId={}, resultId={}, templateCode={}, graphicsTaskId={}",
                    result.getTypesettingId(), recordId, result.getTemplateCode(), workflowId);
        } catch (RuntimeException e) {
            restoreConfirmationAfterFailure(result, workflowId, resolveExceptionMessage(e));
            throw e;
        }
    }

    private NormalizedFormeGenerationRequest buildNormalizedFormeGenerationRequest(
            TypesettingResultInfo result, Map<String, NormalizedLabel> frontLabels, Set<String> withoutFolds,
            List<GangedFormeSection> borderSections) {
        TypesettingElement element = result.getElement();
        List<GangedFormeSection> sections = formeSections(result);
        boolean ganged = !CollectionUtils.isEmpty(sections);
        if (element == null || StringUtils.isBlank(element.getNestedSvg()) || !isPositiveDimension(element.getWidth())
                || !isPositiveDimension(element.getHeight()) || (!ganged && result.getParcelNumber() == null)
                || StringUtils.isBlank(result.getTemplateCode())) {
            throw new IllegalArgumentException("规范化制版缺少原排版 SVG、尺寸或标签数据：" + result.getId());
        }
        String callbackUrl = normalizedFormeCallbackUrl();
        String manufacturerMetaId = result.getManufacturerMetaId();
        String knife;
        List<TypesettingSourceCell> sourceCells;
        var margin = normalizedMargin(result);
        var globalMachining = normalizedFormeProperties.getGlobalMachining();
        List<TypesettingResultInfo> sources = List.of();
        if (ganged) {
            // 同图各段共享工艺和装箱资料。余数直制时，原记录已经离开待拼队列。
            List<String> sourceIds = sections.stream().map(GangedFormeSection::sourceResultId).distinct().toList();
            if (result.getQuantityGroupPlateIds() != null && (PrintSource.isReprint(result.getId())
                    || result.getQuantityGroupPlateIds().contains(sourceIds.getFirst()))) {
                var source = typesettingResultService.findResultInfoById(sourceIds.getFirst());
                validateDirectSource(source, manufacturerMetaId);
                if (!result.getQuantityGroupPlateIds().equals(source.getQuantityGroupPlateIds())) {
                    throw new IllegalStateException("原图余数与拼版不属于同一组");
                }
                sources = List.of(source);
            } else {
                sources = typesettingResultService.findGangingSourceInfos(manufacturerMetaId, sourceIds);
            }
            // 兼容升级前已经创建拼版结果、尚未完成制版的旧任务。
            typesettingResultService.packPendingSingles(sources,
                    () -> packagingBoxService.findActiveByHeight(manufacturerMetaId, BoardPacking.SINGLE_BOX_HEIGHT_MM));
            knife = resolveGangedFormeKnife(sources);
            sourceCells = sources.stream().map(TypesettingResultInfo::getTypesettingCells)
                    .filter(Objects::nonNull).flatMap(Collection::stream)
                    .filter(Objects::nonNull)
                    .filter(cell -> !PrintSource.isMirror(result.getId(), null) || !Boolean.FALSE.equals(cell.getMirrorRequired()))
                    .toList();
            globalMachining = NormalizedBackSlot.ganged(globalMachining, sections, sources, margin.left(), withoutFolds);
        } else {
            knife = resolveFormeKnife(result);
            sourceCells = result.getTypesettingCells();
            globalMachining = NormalizedBackSlot.full(globalMachining, result, margin.left(), withoutFolds,
                    () -> typesettingResultService.findResults(manufacturerMetaId, result.getTypesettingId()).stream()
                            .filter(board -> REMAINDER_BOARD.equals(board.getBoardType()))
                            .map(board -> board.getElement().getHeight()).max(BigDecimal::compareTo).orElse(null));
        }
        var pieces = machiningPieces(sourceCells);
        var machiningItems = buildSliceItems(pieces);
        machiningItems.addAll(NormalizedBackSlot.procedureSlots(pieces));
        FormeBuildContext context = new FormeBuildContext();
        context.setNormalizedMargin(margin);
        context.setTypesettingInfo(result);
        context.setBusinessId(result.getId());
        context.setNestedWidth(element.getWidth());
        context.setNestedHeight(element.getHeight());
        context.setPlateNameSupplier(() -> generatePrintingPlateName(manufacturerMetaId));
        context.setPlateNameBBSupplier(() -> generatePrintingPlateName(manufacturerMetaId));
        context.setQrDataUriGenerator(pltName -> buildQrCodeDataUri(manufacturerMetaId, pltName));
        FormeLayoutBuildResult layout;
        boolean mirror = PrintSource.isMirror(result.getId(), result.getTypesettingId());
        // 升级前已提交的正面只有图片，反面按本面资料重建标签。
        if (mirror && frontLabels != null) {
            layout = normalizedFormeLayoutBuildService.buildMirror(context, sections, frontLabels);
        } else if (ganged) {
            layout = normalizedFormeLayoutBuildService.buildGanged(context, sections, sources);
        } else {
            layout = normalizedFormeLayoutBuildService.build(context);
        }

        NormalizedFormeGenerationRequest.FormeInfo forme = new NormalizedFormeGenerationRequest.FormeInfo();
        forme.setSvgUrl(buildCompleteOssUrl(element.getNestedSvg()));
        forme.setKnife(knife);
        forme.setMargin(context.getNormalizedMargin());
        forme.setMarks(layout.getMarks());
        forme.setAnchorPoints(layout.getAnchorPoints());
        globalMachining = CollectionUtils.isEmpty(result.getQuantityGroupPlateIds())
                ? NormalizedCutting.withLayoutBorder(globalMachining, element, forme.getMargin(), mirror, borderSections)
                : NormalizedCutting.withSectionSeparators(globalMachining, element, forme.getMargin(), mirror, borderSections);
        forme.setMachiningManifest(new NormalizedFormeGenerationRequest.MachiningManifest(
                machiningItems, globalMachining));
        forme.setMachiningMode(normalizedFormeProperties.buildMachiningMode());
        forme.setPrintMode(normalizedFormeProperties.getPrintMode());

        UploadConfig upload = new UploadConfig();
        // 每次提交有独立目录，重试时旧任务写入的资产不会覆盖新任务。
        upload.setUploadPath(appendManufacturerMetaIdToUploadPath(layout.getUploadPath(), result)
                + result.getId() + "/" + result.getConfirmationWorkflowId() + "/");
        upload.setOssConfig(aliCloudAuthService.getObjectStorageTempAuthConfig(result.getId()));

        CallbackConfig callback = new CallbackConfig();
        callback.setCallbackUrl(callbackUrl);
        CallbackCustomValue identity = new CallbackCustomValue();
        identity.setId(result.getId() + "#" + result.getConfirmationWorkflowId());
        callback.setCallbackCustomValue(identity);

        NormalizedFormeGenerationRequest request = new NormalizedFormeGenerationRequest();
        request.setForme(forme);
        request.setOutputs(layout.getOutputs());
        request.setUploadConfig(upload);
        request.setCallbackConfig(callback);
        return request;
    }

    private NormalizedFormeGenerationRequest.Margin normalizedMargin(TypesettingResultInfo result) {
        return normalizedFormeProperties.marginFor(result.getElement().getWidth(),
                PrintSource.isMirror(result.getId(), result.getTypesettingId()));
    }

    private String normalizedFormeCallbackUrl() {
        if (StringUtils.isNotBlank(generateNormalizedFormeCallbackUrl)) {
            return generateNormalizedFormeCallbackUrl.trim();
        }
        if (StringUtils.isBlank(generateFormeUrl)) {
            throw new IllegalArgumentException("规范化制版回调地址未配置");
        }
        return replaceCallbackPath(generateFormeUrl, FORME_CALLBACK_PATH, NORMALIZED_FORME_CALLBACK_PATH);
    }

    public void handleNormalizedFormeCallback(FormeGenerationResponse response) {
        // 新算法通过顶层 id 回传本次制版标识，兼容在途任务的 callbackCustomValue.id。
        FormeCallbackIdentity identity = response != null && StringUtils.contains(response.getId(), '#')
                ? parseFormeCallbackIdentity(response.getId())
                : readFormeCallbackIdentity(response);
        String recordId = identity.recordId();
        String workflowId = identity.workflowId();
        if (StringUtils.isBlank(workflowId)) {
            throw new IllegalArgumentException("规范化制版回调缺少工作流 ID");
        }
        List<String> lockKeys = buildFormeCallbackLockKeys(recordId);
        String lockToken = acquireOperationLocks(lockKeys, "印版生成回调正在处理中，请稍后重试");
        try {
            TypesettingResultInfo result = typesettingResultService.findResultInfoById(recordId);
            if (result == null || !workflowId.equals(result.getConfirmationWorkflowId())
                    || !TypesettingStatus.CONFIRM_IN_PROGRESS.getCode().equals(result.getStatus())
                    || !NORMALIZED_FORME_OPERATION.equals(result.getRemark())) {
                if (result != null && TypesettingResultStatus.COMPLETED.getCode().equals(result.getStatus())
                        && TypesettingLayoutMode.NORMALIZED_SHAPED_TYPESETTING.getCode().equals(result.getLayoutMode())
                        && "success".equalsIgnoreCase(response.getStatus())) {
                    appPrintingPlateService.groupAfterNormalizedForme(result);
                }
                log.info("忽略过期或已处理的规范化制版回调，resultId={}, graphicsTaskId={}", recordId, workflowId);
                return;
            }
            if (typesettingResultService.completeExistingNormalizedPlate(recordId, workflowId)) {
                appPrintingPlateService.groupAfterNormalizedForme(result);
                log.info("已补齐规范化排版结果的完成状态，resultId={}, graphicsTaskId={}", recordId, workflowId);
                return;
            }
            FormeGenerationResponse.Result files = response.getResult();
            if (!"success".equalsIgnoreCase(response.getStatus()) || files == null
                    || StringUtils.isAnyBlank(files.getJson(), files.getFormeSvg()) || files.getPlt() == null
                    || StringUtils.isAnyBlank(files.getPlt().getNormal(), files.getPlt().getReverse())) {
                String reason = StringUtils.defaultIfBlank(response.getError(), "规范化制版回调未返回完整的 JSON、PLT 和 SVG");
                domainTypesettingService.restoreConfirmation(result, workflowId, reason);
                log.warn("规范化制版失败，resultId={}, graphicsTaskId={}, reason={}", recordId, workflowId, reason);
                return;
            }
            PrintingPlateStatus status = FULL_BOARD.equals(result.getBoardType()) && CollectionUtils.isEmpty(formeSections(result))
                    && !Boolean.TRUE.equals(result.getSingleBoard()) && typesettingResultService.hasPendingGanging(
                    result.getManufacturerMetaId(), result.getOrderId())
                    ? PrintingPlateStatus.WAITING : PrintingPlateStatus.PENDING_GROUPING;
            applyFormeGenerationResult(result, files);
            TypesettingElement element = result.getElement();
            var margin = normalizedMargin(result);
            element.setHeight(element.getHeight().add(margin.top()).add(margin.bottom()));
            typesettingResultService.saveNormalizedPlate(result, status, workflowId);
            log.info("规范化制版回调已落库，orderId={}, typesettingId={}, resultId={}, templateCode={}, graphicsTaskId={}, plateStatus={}",
                    result.getOrderId(), result.getTypesettingId(), recordId, result.getTemplateCode(), workflowId, status.getCode());
            appPrintingPlateService.groupAfterNormalizedForme(result);
        } finally {
            releaseOperationLocks(lockKeys, lockToken);
        }
    }

    public void handleGenerateFormeCallback(FormeGenerationResponse response) {
        FormeCallbackIdentity identity = readFormeCallbackIdentity(response);
        // 确认线程和快速返回的算法回调使用不同的锁。
        List<String> callbackLockKeys = buildFormeCallbackLockKeys(identity.recordId());
        String callbackLockToken = acquireOperationLocks(callbackLockKeys, "印版生成回调正在处理中，请稍后重试");
        try {
            doHandleGenerateFormeCallback(response, identity.recordId(), identity.workflowId());
        } finally {
            releaseOperationLocks(callbackLockKeys, callbackLockToken);
        }
    }

    private FormeCallbackIdentity readFormeCallbackIdentity(FormeGenerationResponse response) {
        if (response == null) {
            throw new IllegalArgumentException("印版生成回调参数不能为空");
        }
        String id = null;
        if (response.getCallbackConfig() != null && response.getCallbackConfig().getCallbackCustomValue() != null) {
            id = response.getCallbackConfig().getCallbackCustomValue().getId();
        }
        return parseFormeCallbackIdentity(StringUtils.defaultIfBlank(id, response.getId()));
    }

    private FormeCallbackIdentity parseFormeCallbackIdentity(String id) {
        if (StringUtils.isBlank(id)) {
            throw new IllegalArgumentException("印版生成回调缺少排版记录ID");
        }
        String[] identity = id.split("#", 2);
        if (StringUtils.isBlank(identity[0])) {
            throw new IllegalArgumentException("印版生成回调缺少排版记录ID");
        }
        return new FormeCallbackIdentity(identity[0], identity.length == 2 ? identity[1] : null);
    }

    private record FormeCallbackIdentity(String recordId, String workflowId) {}

    private List<String> buildFormeCallbackLockKeys(String recordId) {
        if (StringUtils.isBlank(recordId)) {
            return Collections.emptyList();
        }
        return Collections.singletonList(FORME_CALLBACK_LOCK_PREFIX + recordId);
    }

    private void doHandleGenerateFormeCallback(FormeGenerationResponse response, String recordId, String workflowId) {
        TypesettingInfo typesettingInfo = domainTypesettingService.findById(recordId);
        if (typesettingInfo == null) {
            throw new IllegalArgumentException("印版生成回调对应的排版记录不存在：" + recordId);
        }
        if (!Objects.equals(workflowId, typesettingInfo.getConfirmationWorkflowId())
                || isFormeCallbackAlreadyHandled(typesettingInfo, response)) {
            log.info("忽略过期或已处理的印版生成回调，recordId={}, status={}", recordId, typesettingInfo.getStatus());
            return;
        }
        if (NORMALIZED_FORME_OPERATION.equals(typesettingInfo.getRemark())) {
            throw new IllegalArgumentException("规范化制版需要使用专用回调接口");
        }
        boolean printSideEffectsPossible = false;
        boolean generatedPlateSaved = typesettingInfo instanceof TypesettingResultInfo
                && PrintingPlateStatus.DISPATCHING.getCode().equals(typesettingInfo.getStatus());
        try {
            if (!"success".equalsIgnoreCase(response.getStatus())) {
                restoreFormeCallbackFailure(typesettingInfo, workflowId,
                        StringUtils.isNotBlank(response.getError()) ? response.getError() : "印版异步生成失败");
                return;
            }
            applyFormeGenerationResult(typesettingInfo, response.getResult());
            if (StringUtils.isBlank(typesettingInfo.getTemplateCode())) {
                typesettingInfo.setTemplateCode(buildTemplateCode(1, 1));
            }
            String remark = typesettingInfo.getRemark() == null ? "" : typesettingInfo.getRemark().trim();
            if ("FORME_OP:LAYOUT".equals(remark)) {
                typesettingInfo.setStatus(TypesettingStatus.PENDING.getCode());
                completeFormeConfirmation(typesettingInfo);
                mergeExistingMarksBeforeUpdate(typesettingInfo);
                domainTypesettingService.saveGeneratedPlate(typesettingInfo);
                return;
            }
            log.info("开始进行打印印版回调参数remark,{}", JsonLogUtil.toJSONString(remark));
            if (remark.startsWith(TypesettingResultService.PRINT_OPERATION_PREFIX)) {
                log.info("开始进行打印印版回调参数,{}", buildTypesettingInfoLogSummary(typesettingInfo));
                String deviceCode = remark.substring(TypesettingResultService.PRINT_OPERATION_PREFIX.length());
                boolean repeatedPrintCallback = TypesettingStatus.PRINTING.getCode().equals(typesettingInfo.getStatus());
                typesettingInfo.setDeviceCode(deviceCode);
                typesettingInfo.setLeaveQuantity(1);
                if (typesettingInfo instanceof TypesettingResultInfo && !generatedPlateSaved) {
                    typesettingInfo.setStatus(PrintingPlateStatus.DISPATCHING.getCode());
                    mergeExistingMarksBeforeUpdate(typesettingInfo);
                    domainTypesettingService.saveGeneratedPlate(typesettingInfo);
                    generatedPlateSaved = true;
                }
                PrintHandoff handoff = preparePrintHandoff(typesettingInfo, deviceCode, repeatedPrintCallback);
                printSideEffectsPossible = true;
                executePrintHandoff(typesettingInfo, handoff);
                return;
            }
            throw new IllegalStateException("印版生成回调无法识别排版操作类型，recordId=" + recordId
                    + "，status=" + typesettingInfo.getStatus()
                    + "，remark=" + typesettingInfo.getRemark());
        }catch (Exception e) {
            log.error("处理印版生成回调异常", e);
            String reason = "印版生成回调处理异常：" + resolveExceptionMessage(e);
            if (printSideEffectsPossible) {
                completeFormeConfirmation(typesettingInfo);
                markTypesettingFailed(typesettingInfo, printHandoffFailure(reason));
            } else if (generatedPlateSaved) {
                typesettingInfo.setStatus(TypesettingStatus.PENDING.getCode());
                typesettingInfo.setRemark(reason);
                domainTypesettingService.updateTypesetting(typesettingInfo);
            } else {
                restoreFormeCallbackFailure(typesettingInfo, workflowId, reason);
            }
            throw new IllegalStateException("处理印版生成回调异常：" + resolveExceptionMessage(e), e);
        }

    }

    private PrintHandoff preparePrintHandoff(TypesettingInfo typesettingInfo, String deviceCode,
                                             boolean repeatedPrintCallback) {
        boolean skipQuantityTransferForMirror = isMirrorTypesettingInfo(typesettingInfo);
        Set<String> visitedTypesettingKeys = new HashSet<>();
        Map<String, Integer> productionPieceUsage = new LinkedHashMap<>();
        collectProductionPieceUsageForQuantityTransfer(typesettingInfo, 1, visitedTypesettingKeys, productionPieceUsage);
        int plateUseCount = typesettingInfo.getLeaveQuantity() != null && typesettingInfo.getLeaveQuantity() > 0
                ? typesettingInfo.getLeaveQuantity() : 1;
        Set<String> productionPieceIds = collectProductionPieceIdsForDownload(typesettingInfo);
        productionPieceIds.addAll(productionPieceUsage.keySet());
        ManufacturerDeviceCfg device = findDeviceCfgByDeviceCode(typesettingInfo.getManufacturerMetaId(), deviceCode);
        mergeExistingMarksBeforeUpdate(typesettingInfo);
        Set<String> plts = new LinkedHashSet<>();
        collectRequiredPltsRecursive(typesettingInfo, plts, new HashSet<>());
        TypesettingElement element = typesettingInfo.getElement();
        String formeSvg = element == null ? null : element.getFormeSvg();
        if (StringUtils.isNoneBlank(ossBucket, ossEndpoint)) {
            formeSvg = buildCompleteOssUrl(formeSvg);
        }
        var files = new PrintTaskFactory.PlateFiles(typesettingInfo.getId(), typesettingInfo.getTypesettingId(),
                element == null ? null : element.getJson(), formeSvg,
                collectTypesettingMarks(typesettingInfo).values(), plts);
        var targets = printTaskFactory.forDevice(typesettingInfo.getManufacturerMetaId(), device, !plts.isEmpty());
        List<TypesettingPrintTask> tasks = printTaskFactory.build(targets, files, productionPieceIds,
                isSublimationTypesetting(typesettingInfo) && skipQuantityTransferForMirror);
        Map<String, Integer> requiredQuantities = repeatedPrintCallback || skipQuantityTransferForMirror
                ? Map.of() : resolveQuantitiesToPrinting(productionPieceUsage, plateUseCount);
        return new PrintHandoff(requiredQuantities, tasks);
    }

    private record PrintHandoff(Map<String, Integer> requiredQuantities, List<TypesettingPrintTask> tasks) {}

    private void executePrintHandoff(TypesettingInfo typesettingInfo, PrintHandoff handoff) {
        Map<String, Integer> requiredQuantities = handoff.requiredQuantities();
        long transferred = requiredQuantities.isEmpty() ? 0
                : productionPieceService.transferTypesettingQuantitiesToPrinting(requiredQuantities);
        if (transferred != requiredQuantities.size()) {
            throw new IllegalStateException("生产工件数量并发变更，期望转移="
                    + requiredQuantities.size() + "，实际转移=" + transferred);
        }
        savePrintTasksAndNotify(handoff.tasks());
        typesettingInfo.setStatus(TypesettingStatus.PRINTING.getCode());
        completeFormeConfirmation(typesettingInfo);
        domainTypesettingService.updateTypesetting(typesettingInfo);
    }

    void savePrintTasksAndNotify(List<TypesettingPrintTask> tasks) {
        if (tasks.isEmpty()) {
            log.warn("打印任务列表为空，跳过 RocketMQ 通知，topic={}", PRINT_TASK_TOPIC);
            return;
        }
        tasks.forEach(typesettingPrintTaskService::saveOrUpdate);
        if (rocketMQTemplate == null) {
            log.warn("RocketMQ 未配置，打印任务已保存但未发送通知，topic={}, taskCount={}, typesettingInfoId={}",
                    PRINT_TASK_TOPIC, tasks.size(), tasks.getFirst().getTypesettingInfoId());
            return;
        }
        // 同一设备可能同时接收主任务和 PLT 任务，仅在单个任务内去重。
        for (TypesettingPrintTask task : tasks) {
            if (CollectionUtils.isEmpty(task.getDeviceCode())) {
                log.warn("打印任务无目标设备，跳过 RocketMQ 通知，topic={}, taskId={}, typesettingInfoId={}",
                        PRINT_TASK_TOPIC, task.getId(), task.getTypesettingInfoId());
                continue;
            }
            for (String deviceCode : new LinkedHashSet<>(task.getDeviceCode())) {
                if (StringUtils.isBlank(deviceCode)) {
                    log.warn("打印设备编号为空，跳过 RocketMQ 通知，topic={}, taskId={}, typesettingInfoId={}",
                            PRINT_TASK_TOPIC, task.getId(), task.getTypesettingInfoId());
                    continue;
                }
                sendPrintTaskNotification(task, deviceCode);
            }
        }
    }

    private String buildPrintTaskMessageBody(TypesettingPrintTask task) {
        TypesettingDownloadTaskData data = task.getData();
        if (data == null || CollectionUtils.isEmpty(data.getMarks())) {
            return JSON.toJSONString(task);
        }
        // 设备从 imamges 下载图片和标记，仅合并消息副本，保留落库任务的独立文件清单。
        TypesettingDownloadTaskData messageData = new TypesettingDownloadTaskData();
        BeanUtils.copyProperties(data, messageData);
        messageData.setImamges(Stream.of(data.getImamges(), data.getMarks())
                .filter(Objects::nonNull)
                .flatMap(List::stream)
                .filter(StringUtils::isNotBlank)
                .distinct()
                .toList());
        TypesettingPrintTask body = new TypesettingPrintTask();
        BeanUtils.copyProperties(task, body);
        body.setData(messageData);
        return JSON.toJSONString(body);
    }

    private void sendPrintTaskNotification(TypesettingPrintTask task, String deviceCode) {
        try {
            var message = MessageBuilder.withPayload(buildPrintTaskMessageBody(task))
                    .setHeader(RocketMQHeaders.KEYS, PRINT_TASK_TOPIC + ":" + deviceCode)
                    .build();
            SendResult result = rocketMQTemplate.syncSend(PRINT_TASK_TOPIC, message);
            if (result == null) {
                log.error("打印任务 RocketMQ 未返回发送结果，topic={}, taskId={}, typesettingInfoId={}, deviceCode={}",
                        PRINT_TASK_TOPIC, task.getId(), task.getTypesettingInfoId(), deviceCode);
                return;
            }
            // 非 SEND_OK 时消息仍可能已写入，保留回执供核对，避免重复下发打印任务。
            var receiptLog = result.getSendStatus() == SendStatus.SEND_OK ? log.atInfo() : log.atError();
            receiptLog.log("打印任务 RocketMQ 发送结果，topic={}, taskId={}, typesettingInfoId={}, deviceCode={}, "
                            + "sendStatus={}, msgId={}, offsetMsgId={}, messageQueue={}, queueOffset={}",
                    PRINT_TASK_TOPIC, task.getId(), task.getTypesettingInfoId(), deviceCode,
                    result.getSendStatus(), result.getMsgId(), result.getOffsetMsgId(),
                    result.getMessageQueue(), result.getQueueOffset());
        } catch (RuntimeException e) {
            log.warn("打印任务已保存，RocketMQ 通知失败，topic={}, taskId={}, typesettingInfoId={}, deviceCode={}",
                    PRINT_TASK_TOPIC, task.getId(), task.getTypesettingInfoId(), deviceCode, e);
        }
    }

    private String printHandoffFailure(String reason) {
        return reason + "；打印交接可能已发生，请核对工件数量和设备任务后再处理";
    }

    private void completeFormeConfirmation(TypesettingInfo info) {
        info.setRemark(null);
        info.setConfirmationWorkflowId(null);
        info.setConfirmationPreviousStatus(null);
    }

    private void restoreFormeCallbackFailure(TypesettingInfo info, String workflowId, String reason) {
        if (workflowId != null) {
            TypesettingInfo current = info.getConfirmationWorkflowId() == null
                    ? domainTypesettingService.findById(info.getId()) : info;
            domainTypesettingService.restoreConfirmation(current, workflowId, reason);
        } else if (TypesettingStatus.isFormeInProgress(info.getStatus())
                || TypesettingStatus.CONFIRMED.getCode().equals(info.getStatus())) {
            info.setStatus(TypesettingStatus.CONFIRMING.getCode());
            info.setRemark(reason);
            domainTypesettingService.updateTypesetting(info);
        } else {
            markTypesettingFailed(info, reason);
        }
    }

    private boolean isFormeCallbackAlreadyHandled(TypesettingInfo info, FormeGenerationResponse response) {
        String status = info.getStatus();
        if (TypesettingStatus.isFormeInProgress(status) || TypesettingStatus.CONFIRMED.getCode().equals(status)) {
            return false;
        }
        if (info instanceof TypesettingResultInfo && PrintingPlateStatus.DISPATCHING.getCode().equals(status)) {
            return !("success".equalsIgnoreCase(response.getStatus())
                    && StringUtils.startsWith(info.getRemark(), TypesettingResultService.PRINT_OPERATION_PREFIX));
        }
        // Legacy printing callbacks can finish an already-persisted handoff with an operation marker.
        return !("success".equalsIgnoreCase(response.getStatus())
                && TypesettingStatus.PRINTING.getCode().equals(status)
                && StringUtils.startsWith(info.getRemark(), "FORME_OP:PRINT:"));
    }

    private String buildTypesettingInfoLogSummary(TypesettingInfo typesettingInfo) {
        if (typesettingInfo == null) {
            return "null";
        }
        return "id=" + typesettingInfo.getId()
                + ", typesettingId=" + typesettingInfo.getTypesettingId()
                + ", status=" + typesettingInfo.getStatus()
                + ", remark=" + typesettingInfo.getRemark()
                + ", manufacturerMetaId=" + typesettingInfo.getManufacturerMetaId()
                + ", layoutMode=" + typesettingInfo.getLayoutMode()
                + ", templateCode=" + typesettingInfo.getTemplateCode()
                + ", cells=" + (typesettingInfo.getTypesettingCells() == null ? 0 : typesettingInfo.getTypesettingCells().size())
                + ", procedureNodes=" + (typesettingInfo.getProcedureFlow() == null
                || typesettingInfo.getProcedureFlow().getNodes() == null ? 0 : typesettingInfo.getProcedureFlow().getNodes().size())
                + ", marks=" + (typesettingInfo.getMarks() == null ? 0 : typesettingInfo.getMarks().size());
    }

    private void markTypesettingFailed(TypesettingInfo typesettingInfo, String reason) {
        if (typesettingInfo == null) {
            return;
        }
        typesettingInfo.setStatus(TypesettingStatus.FAILED.getCode());
        typesettingInfo.setRemark(StringUtils.isNotBlank(reason) ? reason : "印版处理失败");
        mergeExistingMarksBeforeUpdate(typesettingInfo);
        domainTypesettingService.updateTypesetting(typesettingInfo);
    }

    private void markTypesettingsFailed(Collection<TypesettingInfo> typesettingInfos, String reason) {
        if (typesettingInfos == null || typesettingInfos.isEmpty()) {
            return;
        }
        domainTypesettingService.batchUpdateCallbackFailure(typesettingInfos, reason);
    }

    private String resolveExceptionMessage(Exception e) {
        if (e == null) {
            return "未知错误";
        }
        return StringUtils.isNotBlank(e.getMessage()) ? e.getMessage() : e.getClass().getSimpleName();
    }

    private static class TypesettingPreAlgorithmValidationException extends RuntimeException {
        private TypesettingPreAlgorithmValidationException(String message) {
            super(message);
        }

        private TypesettingPreAlgorithmValidationException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    private boolean requireManufacturerMetaId(TypesettingLayoutMode layoutMode) {
        layoutMode = resolveLayoutRuleMode(layoutMode);
        return TypesettingLayoutMode.SHAPED_CUTTING_PLT_QR_CIRCLE == layoutMode
                || TypesettingLayoutMode.SHAPED_CUTTING_PLT_QR_CROSS == layoutMode
                || TypesettingLayoutMode.SHAPED_CUTTING_PLT_QR_CIRCLE_5MM == layoutMode
                || TypesettingLayoutMode.SHAPED_CUTTING_PLT_QR_CROSS_5MM == layoutMode
                || TypesettingLayoutMode.RECT_TYPESETTING_PLT_QR_CIRCLE == layoutMode
                || TypesettingLayoutMode.RECT_TYPESETTING_PLT_QR_CROSS == layoutMode
                || TypesettingLayoutMode.GRID_TYPESETTING_PLT_QR_CIRCLE == layoutMode
                || TypesettingLayoutMode.GRID_TYPESETTING_PLT_QR_CROSS == layoutMode;
    }

    private ManufacturerDeviceCfg findDeviceCfgByDeviceCode(String manufacturerMetaId, String deviceCode) {
        Map<String, Object> filters = new HashMap<>();
        filters.put("deviceCode", deviceCode);
        if (StringUtils.isNotBlank(manufacturerMetaId)) {
            filters.put("manufacturerMetaId", manufacturerMetaId);
        }
        List<ManufacturerDeviceCfg> deviceCfgs = manufacturerDeviceCfgRepository.filterList(1, 1, filters);
        if (deviceCfgs == null || deviceCfgs.isEmpty()) {
            throw new IllegalArgumentException("设备编号不存在：" + deviceCode);
        }
        return deviceCfgs.get(0);
    }


    private void collectProductionPieceUsageForQuantityTransfer(TypesettingInfo typesettingInfo,
                                                                 int multiplier,
                                                                 Set<String> visitedTypesettingKeys,
                                                                 Map<String, Integer> productionPieceUsage) {
        collectProductionPieceUsage(typesettingInfo, multiplier, visitedTypesettingKeys, productionPieceUsage, isMirrorTypesettingInfo(typesettingInfo));
    }

    private void collectProductionPieceUsage(TypesettingInfo typesettingInfo,
                                             int multiplier,
                                             Set<String> visitedTypesettingKeys,
                                             Map<String, Integer> productionPieceUsage) {
        collectProductionPieceUsage(typesettingInfo, multiplier, visitedTypesettingKeys, productionPieceUsage, false);
    }


    private boolean isMirrorTypesettingInfo(TypesettingInfo typesettingInfo) {
        if (typesettingInfo == null) {
            return false;
        }
        return isMirrorTypesettingId(typesettingInfo.getTypesettingId()) || isMirrorTypesettingId(typesettingInfo.getId());
    }

    private boolean isMirrorTypesettingId(String typesettingId) {
        return StringUtils.isNotBlank(typesettingId) && typesettingId.endsWith("-Mirror");
    }

    private void collectProductionPieceUsage(TypesettingInfo typesettingInfo,
                                             int multiplier,
                                             Set<String> visitedTypesettingKeys,
                                             Map<String, Integer> productionPieceUsage,
                                             boolean mirrorBranch) {
        if (typesettingInfo == null || StringUtils.isBlank(typesettingInfo.getId())) {
            return;
        }
        String currentKey = "id:" + typesettingInfo.getId();
        if (visitedTypesettingKeys.contains(currentKey)) {
            return;
        }
        visitedTypesettingKeys.add(currentKey);
        if (typesettingInfo.getTypesettingCells() == null) {
            visitedTypesettingKeys.remove(currentKey);
            return;
        }
        for (TypesettingSourceCell cell : typesettingInfo.getTypesettingCells()) {
            if (cell == null || StringUtils.isBlank(cell.getSourceType()) || StringUtils.isBlank(cell.getSourceId())) {
                continue;
            }
            int cellQuantity = cell.getQuantity() != null && cell.getQuantity() > 0 ? cell.getQuantity() : 1;
            int currentMultiplier = multiplier * cellQuantity;
            if (TypesettingSourceType.PART.getCode().equals(cell.getSourceType())) {
                if (!mirrorBranch) {
                    productionPieceUsage.merge(cell.getSourceId(), currentMultiplier, Integer::sum);
                }
                continue;
            }
            if (!TypesettingSourceType.TYPESETTING.getCode().equals(cell.getSourceType())) {
                continue;
            }
            TypesettingInfo nestedInfo = domainTypesettingService.findById(cell.getSourceId());
            if (nestedInfo == null || StringUtils.isBlank(nestedInfo.getId())) {
                continue;
            }
            boolean nestedMirrorBranch = mirrorBranch || isMirrorTypesettingInfo(nestedInfo);
            collectProductionPieceUsage(nestedInfo, currentMultiplier, visitedTypesettingKeys, productionPieceUsage, nestedMirrorBranch);

            // 需要查看对应 -Mirror 印版，但其 productionPiece 用量不参与扣减统计
            if (!isMirrorTypesettingInfo(nestedInfo)) {
                TypesettingInfo mirrorNestedInfo = findMirrorTypesettingInfo(nestedInfo);
                if (mirrorNestedInfo != null && StringUtils.isNotBlank(mirrorNestedInfo.getId())) {
                    collectProductionPieceUsage(mirrorNestedInfo, currentMultiplier, visitedTypesettingKeys, productionPieceUsage, true);
                }
            }
        }
        visitedTypesettingKeys.remove(currentKey);
    }

    private Set<String> collectProductionPieceIdsForDownload(TypesettingInfo typesettingInfo) {
        LinkedHashSet<String> productionPieceIds = new LinkedHashSet<>();
        collectProductionPieceIdsForDownloadRecursive(typesettingInfo, productionPieceIds, new HashSet<>());
        return productionPieceIds;
    }

    private void collectProductionPieceIdsForDownloadRecursive(TypesettingInfo typesettingInfo,
                                                                Set<String> productionPieceIds,
                                                                Set<String> visitedTypesettingKeys) {
        if (typesettingInfo == null || StringUtils.isBlank(typesettingInfo.getId())) {
            return;
        }
        String currentKey = "id:" + typesettingInfo.getId();
        if (!visitedTypesettingKeys.add(currentKey)) {
            return;
        }
        try {
            if (typesettingInfo.getTypesettingCells() == null) {
                return;
            }
            for (TypesettingSourceCell cell : typesettingInfo.getTypesettingCells()) {
                if (cell == null || StringUtils.isBlank(cell.getSourceType()) || StringUtils.isBlank(cell.getSourceId())) {
                    continue;
                }
                if (TypesettingSourceType.PART.getCode().equals(cell.getSourceType())) {
                    productionPieceIds.add(cell.getSourceId());
                    continue;
                }
                if (!TypesettingSourceType.TYPESETTING.getCode().equals(cell.getSourceType())) {
                    continue;
                }
                TypesettingInfo nestedInfo = domainTypesettingService.findById(cell.getSourceId());
                collectProductionPieceIdsForDownloadRecursive(nestedInfo, productionPieceIds, visitedTypesettingKeys);
            }
        } finally {
            visitedTypesettingKeys.remove(currentKey);
        }
    }

    private Map<String, Integer> resolveQuantitiesToPrinting(Map<String, Integer> productionPieceUsage, int plateUseCount) {
        if (productionPieceUsage == null || productionPieceUsage.isEmpty() || plateUseCount <= 0) {
            return Map.of();
        }
        Map<String, ProductionPiece> piecesById = productionPieceService.findByIds(productionPieceUsage.keySet());
        Map<String, Integer> requiredQuantities = new LinkedHashMap<>();
        for (Map.Entry<String, Integer> entry : productionPieceUsage.entrySet()) {
            String productionPieceRecordId = entry.getKey();
            int requiredQuantity = entry.getValue() * plateUseCount;
            if (requiredQuantity <= 0) {
                continue;
            }
            ProductionPiece piece = piecesById.get(productionPieceRecordId);
            if (piece == null || piece.getProcedureFlow() == null || piece.getProcedureFlow().getNodes() == null) {
                continue;
            }
            ProcedureFlowNode typesettingNode = null;
            ProcedureFlowNode printingNode = null;
            for (ProcedureFlowNode node : piece.getProcedureFlow().getNodes()) {
                if (node == null || StringUtils.isBlank(node.getNodeName())) {
                    continue;
                }
                if ("排版中".equals(node.getNodeName())) {
                    typesettingNode = node;
                } else if ("打印中".equals(node.getNodeName())) {
                    printingNode = node;
                }
            }
            if (typesettingNode == null || printingNode == null) {
                continue;
            }
            int typesettingQuantity = typesettingNode.getPieceQuantity() == null ? 0 : typesettingNode.getPieceQuantity();
            if (typesettingQuantity < requiredQuantity) {
                throw new RuntimeException("零件 " + productionPieceRecordId + " 的“排版中”数量不足，需求="
                        + requiredQuantity + "，当前=" + typesettingQuantity);
            }
            requiredQuantities.put(productionPieceRecordId, requiredQuantity);
        }
        return requiredQuantities;
    }

    private Map<String, String> collectTypesettingMarks(TypesettingInfo rootTypesettingInfo) {
        LinkedHashMap<String, String> marks = new LinkedHashMap<>();
        if (isSublimationTypesetting(rootTypesettingInfo) && isMirrorTypesettingInfo(rootTypesettingInfo)) {
            return marks;
        }
        collectTypesettingMarksRecursive(rootTypesettingInfo, marks, new HashSet<>());
        return marks;
    }

    private void collectTypesettingMarksRecursive(TypesettingInfo typesettingInfo,
                                                  LinkedHashMap<String, String> marks,
                                                  Set<String> visitedIds) {
        if (typesettingInfo == null || StringUtils.isBlank(typesettingInfo.getId()) || visitedIds.contains(typesettingInfo.getId())) {
            return;
        }
        visitedIds.add(typesettingInfo.getId());
        if (typesettingInfo.getMarks() != null && !typesettingInfo.getMarks().isEmpty()) {
            for (Map.Entry<String, String> entry : typesettingInfo.getMarks().entrySet()) {
                if (StringUtils.isNotBlank(entry.getValue())) {
                    marks.put(typesettingInfo.getId() + ":" + entry.getKey(), entry.getValue());
                }
            }
        }
        if (typesettingInfo.getTypesettingCells() == null) {
            return;
        }
        for (TypesettingSourceCell cell : typesettingInfo.getTypesettingCells()) {
            if (cell == null || !TypesettingSourceType.TYPESETTING.getCode().equals(cell.getSourceType()) || StringUtils.isBlank(cell.getSourceId())) {
                continue;
            }
            TypesettingInfo childTypesetting = domainTypesettingService.findById(cell.getSourceId());
            if (childTypesetting != null) {
                collectTypesettingMarksRecursive(childTypesetting, marks, visitedIds);
            }
        }
    }


    private void collectRequiredPltsRecursive(TypesettingInfo typesettingInfo,
                                              Set<String> pltSet,
                                              Set<String> visitedIds) {
        if (typesettingInfo == null) {
            return;
        }
        String visitedKey = resolveTypesettingVisitedKey(typesettingInfo);
        if (StringUtils.isNotBlank(visitedKey) && !visitedIds.add(visitedKey)) {
            return;
        }
        if (isRequirePltFile(typesettingInfo)) {
            TypesettingElement element = typesettingInfo.getElement();
            if (element != null && element.getPlt() != null) {
                if (StringUtils.isNotBlank(element.getPlt().getNormal())) {
                    pltSet.add(element.getPlt().getNormal());
                }
                if (StringUtils.isNotBlank(element.getPlt().getReverse())) {
                    pltSet.add(element.getPlt().getReverse());
                }
            }
        }
        if (typesettingInfo.getTypesettingCells() == null || typesettingInfo.getTypesettingCells().isEmpty()) {
            return;
        }
        for (TypesettingSourceCell cell : typesettingInfo.getTypesettingCells()) {
            if (cell == null || !TypesettingSourceType.TYPESETTING.getCode().equals(cell.getSourceType()) || StringUtils.isBlank(cell.getSourceId())) {
                continue;
            }
            if (visitedIds.contains(cell.getSourceId())) {
                continue;
            }
            TypesettingInfo cellTypesetting = domainTypesettingService == null ? null : domainTypesettingService.findById(cell.getSourceId());
            collectRequiredPltsRecursive(cellTypesetting, pltSet, visitedIds);
        }
    }

    private String resolveTypesettingVisitedKey(TypesettingInfo typesettingInfo) {
        if (typesettingInfo == null) {
            return null;
        }
        if (StringUtils.isNotBlank(typesettingInfo.getId())) {
            return typesettingInfo.getId();
        }
        return typesettingInfo.getTypesettingId();
    }

    private boolean isRequirePltFile(TypesettingInfo typesettingInfo) {
        if (typesettingInfo == null) {
            return false;
        }
        if (StringUtils.isNotBlank(typesettingInfo.getLayoutMode())) {
            TypesettingLayoutMode layoutMode = TypesettingLayoutMode.fromCode(typesettingInfo.getLayoutMode());
            return layoutMode != null && layoutMode.isRequirePltFile();
        }
        return Boolean.TRUE.equals(typesettingInfo.getRequirePltFile());
    }


    /**
     * 开始打印：将排版数据根据状态机改为打印中状态
     *
     * @param productionPieceIds 生产工件 ID 列表
     * @return 操作结果
     */
    public ConfirmPrintResult startPrint(List<String> productionPieceIds) {
        if (productionPieceIds == null || productionPieceIds.isEmpty()) {
            throw new RuntimeException("生产工件 ID 列表不能为空");
        }

        List<ProductionPiece> productionPieces = new ArrayList<>();

        for (String pieceId : productionPieceIds) {
            try {
                // 使用状态机方法更新为打印中状态
                productionPieceService.startPrinting(pieceId);

                // 获取更新后的工件信息
                ProductionPiece piece = productionPieceService.findById(pieceId);
                productionPieces.add(piece);

            } catch (Exception e) {
                System.err.println("更新生产工件 " + pieceId + " 状态失败：" + e.getMessage());
            }
        }

        ConfirmPrintResult result = new ConfirmPrintResult();
        result.setSuccess(true);
        result.setMessage("开始打印成功，共更新 " + productionPieces.size() + " 个工件为打印中状态");
        result.setUpdatedPieceCount(productionPieces.size());
        result.setUpdatedPieceIds(productionPieces.stream()
                .map(ProductionPiece::getId)
                .collect(Collectors.toList()));

        return result;
    }

    /**
     * 释放排版：删除排版文件，将参与的零件状态改回待排版状态
     *
     * @param typesettingIds 排版 ID 列表
     * @return 操作结果
     */
    public ReleaseLayoutResult releaseLayout(List<String> typesettingIds) {
        return releaseLayout(typesettingIds, null);
    }

    public ReleaseLayoutResult releaseLayout(List<String> typesettingIds, String factory) {
        if (typesettingIds == null || typesettingIds.isEmpty()) {
            throw new RuntimeException("排版ID列表不能为空");
        }

        List<String> operationLockKeys = typesettingIds.stream()
                .filter(StringUtils::isNotBlank)
                .distinct()
                .flatMap(id -> {
                    TypesettingInfo info = domainTypesettingService.findById(id);
                    if (info != null && factory != null && !factory.equals(info.getManufacturerMetaId())) {
                        throw new IllegalArgumentException("禁止释放其他工厂的印版");
                    }
                    Stream<String> recordLocks = buildTypesettingOperationLockKeys(info, id).stream();
                    if (info == null || StringUtils.isBlank(info.getTypesettingId())) {
                        return recordLocks;
                    }
                    Stream<String> plates = info.getTypesettingCells() == null ? Stream.empty()
                            : info.getTypesettingCells().stream().filter(Objects::nonNull)
                            .filter(cell -> TypesettingSourceType.TYPESETTING.getCode().equals(cell.getSourceType()))
                            .map(cell -> buildTypesettingOperationLockKey(cell.getSourceId()));
                    return Stream.concat(Stream.concat(recordLocks, plates),
                            Stream.of(buildNestingCallbackLockKey(info.getTypesettingId())));
                })
                .distinct()
                .sorted()
                .toList();
        String operationLockToken = acquireOperationLocks(operationLockKeys, "排版记录正在处理中，暂时不能释放");
        try {
            return doReleaseLayout(typesettingIds, factory);
        } finally {
            releaseOperationLocks(operationLockKeys, operationLockToken);
        }
    }

    private ReleaseLayoutResult doReleaseLayout(List<String> typesettingIds, String factory) {
        Date nestingReleaseCutoff = new Date(System.currentTimeMillis()
                - TimeUnit.MINUTES.toMillis(NESTING_RELEASE_TIMEOUT_MINUTES));
        Map<String, TypesettingInfo> typesettingInfoMap = new LinkedHashMap<>();
        for (String typesettingId : typesettingIds) {
            if (StringUtils.isBlank(typesettingId) || typesettingInfoMap.containsKey(typesettingId)) {
                continue;
            }
            TypesettingInfo info = domainTypesettingService.findById(typesettingId);
            if (info != null && factory != null && !factory.equals(info.getManufacturerMetaId())) {
                throw new IllegalArgumentException("禁止释放其他工厂的印版");
            }
            if (info != null && TypesettingStatus.isFormeInProgress(info.getStatus())) {
                throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams, "存在正在确认或下发的印版，不允许释放");
            }
            if (info != null && TypesettingStatus.isLayoutInProgress(info.getStatus())
                    && !canReleaseTimedOutNesting(info, nestingReleaseCutoff)) {
                throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams,
                        "存在排版中的印版，不允许释放");
            }
            typesettingInfoMap.put(typesettingId, info);
        }

        List<String> releasedPieceIds = new ArrayList<>();
        List<String> errorMessages = new ArrayList<>();
        List<String> deletedLayoutIds = new ArrayList<>();
        Set<String> processedLayoutIds = new LinkedHashSet<>();

        for (String typesettingId : typesettingIds) {
            if (StringUtils.isBlank(typesettingId) || processedLayoutIds.contains(typesettingId)) {
                continue;
            }
            TypesettingInfo info = typesettingInfoMap.get(typesettingId);
            if (info == null || StringUtils.isBlank(info.getId())) {
                errorMessages.add("排版记录不存在: " + typesettingId);
                continue;
            }
            // 失败回调尚未生成成品，仅按原印版的占用明细释放，不按相近编号查找镜像。
            boolean failedNesting = Boolean.TRUE.equals(info.getNestingFailed());
            TypesettingInfo pairedMirrorTypesetting = failedNesting ? null : findReleaseLayoutMirrorPair(info);
            if (pairedMirrorTypesetting != null && StringUtils.isNotBlank(pairedMirrorTypesetting.getId())) {
                boolean pairedLayoutCanRelease = pairedMirrorTypesetting.getLeaveQuantity() != null
                        && pairedMirrorTypesetting.getLeaveQuantity() != 0
                        && TypesettingStatus.PENDING.getCode().equals(pairedMirrorTypesetting.getStatus());
                if (!pairedLayoutCanRelease) {
                    errorMessages.add("排版记录 " + info.getId() + " 的正面或反面文件已经被使用，无法释放");
                    continue;
                }
            }

            TypesettingInfo mirrorTypesetting = failedNesting ? null : findMirrorTypesettingInfo(info);
            if (mirrorTypesetting != null && !Objects.equals(info.getManufacturerMetaId(), mirrorTypesetting.getManufacturerMetaId())) {
                throw new IllegalArgumentException("禁止释放其他工厂的镜像印版");
            }
            try {
                SingleLayoutReleaseResult singleResult = releaseSingleLayout(info, mirrorTypesetting);
                releasedPieceIds.addAll(singleResult.releasedPieceIds());
                deletedLayoutIds.addAll(singleResult.deletedLayoutIds());
                processedLayoutIds.addAll(singleResult.deletedLayoutIds());
            } catch (Exception e) {
                errorMessages.add("释放排版记录失败(" + info.getId() + "): " + e.getMessage());
            }
        }

        return buildReleaseLayoutResult(errorMessages, releasedPieceIds, deletedLayoutIds);
    }

    private boolean canReleaseTimedOutNesting(TypesettingInfo info, Date cutoff) {
        if (!TypesettingStatus.IN_PROGRESS.getCode().equals(info.getStatus())) {
            return false;
        }
        // 先准备图形再提交算法的印版，在进入排版中时会刷新更新时间。
        Date startedAt = info.getUpdateTime() != null ? info.getUpdateTime() : info.getCreateTime();
        return startedAt != null && startedAt.before(cutoff);
    }

    /**
     * 单张印版的释放步骤。当前 MongoDB 为 standalone 部署，因此不启动 MongoDB 事务；
     * 先批量回退该印版的全部零件，成功后再更新来源印版并删除当前印版。
     */
    private SingleLayoutReleaseResult releaseSingleLayout(TypesettingInfo info, TypesettingInfo mirrorTypesetting) {
        Map<String, Integer> productionPieceRollbackQuantity = new LinkedHashMap<>();
        Map<String, Integer> typesettingRollbackQuantity = new LinkedHashMap<>();
        List<TypesettingSourceCell> usedCells = info.getTypesettingCells();
        if ((usedCells == null || usedCells.isEmpty()) && info.getElement() != null
                && StringUtils.isNotBlank(info.getElement().getNestedSvg())) {
            usedCells = extractUsedSourceCells(info.getTypesettingId(), info.getElement().getNestedSvg());
        }
        for (TypesettingSourceCell usedCell : usedCells == null
                ? Collections.<TypesettingSourceCell>emptyList() : usedCells) {
            if (usedCell == null || StringUtils.isBlank(usedCell.getSourceType())
                    || StringUtils.isBlank(usedCell.getSourceId())) {
                continue;
            }
            int usedQuantity = usedCell.getQuantity() == null || usedCell.getQuantity() <= 0
                    ? 1 : usedCell.getQuantity();
            if (TypesettingSourceType.PART.getCode().equals(usedCell.getSourceType())) {
                if (!isMirrorTypesettingInfo(info)) {
                    productionPieceRollbackQuantity.merge(usedCell.getSourceId(), usedQuantity, Integer::sum);
                }
            } else if (TypesettingSourceType.TYPESETTING.getCode().equals(usedCell.getSourceType())) {
                typesettingRollbackQuantity.merge(usedCell.getSourceId(), usedQuantity, Integer::sum);
            }
        }

        List<PieceQuantityTransfer> rollbackTransfers = productionPieceRollbackQuantity.entrySet().stream()
                .map(entry -> new PieceQuantityTransfer(entry.getKey(), "NODE_TYPESETTING_IN_PROGRESS",
                        "NODE_TYPESETTING", entry.getValue()))
                .toList();
        log.info("释放排版开始回退零件数量, typesettingId={}, typesettingRecordId={}, rollbackQuantities={}",
                info.getTypesettingId(), info.getId(), productionPieceRollbackQuantity);
        productionPieceService.releaseLayoutOnce(info.getManufacturerMetaId(), info.getId(), rollbackTransfers);
        log.info("释放排版完成回退零件数量, typesettingId={}, typesettingRecordId={}, rollbackCount={}",
                info.getTypesettingId(), info.getId(), rollbackTransfers.size());

        for (Map.Entry<String, Integer> entry : typesettingRollbackQuantity.entrySet()) {
            TypesettingInfo sourceTypesetting = domainTypesettingService.findById(entry.getKey());
            if (sourceTypesetting == null || StringUtils.isBlank(sourceTypesetting.getId())) {
                throw new BusinessNotAllowException(ApiResponse.RepStatusCode.badParams,
                        "来源印版不存在: " + entry.getKey());
            }
            if (!Objects.equals(sourceTypesetting.getManufacturerMetaId(), info.getManufacturerMetaId())) {
                throw new IllegalArgumentException("禁止跨工厂退还来源印版");
            }
            var receipts = sourceTypesetting.getLayoutReleaseIds() == null
                    ? new ArrayList<String>() : new ArrayList<>(sourceTypesetting.getLayoutReleaseIds());
            if (receipts.contains(info.getId())) continue;
            receipts.add(info.getId());
            sourceTypesetting.setLayoutReleaseIds(receipts);
            sourceTypesetting.setStatus(TypesettingStatus.PENDING.getCode());
            sourceTypesetting.setLeaveQuantity(Math.addExact(Objects.requireNonNullElse(sourceTypesetting.getLeaveQuantity(), 0),
                    entry.getValue()));
            domainTypesettingService.updateTypesetting(sourceTypesetting);
        }

        List<String> deletedIds = new ArrayList<>();
        domainTypesettingService.deleteTypesetting(info.getId());
        deletedIds.add(info.getId());
        if (mirrorTypesetting != null && StringUtils.isNotBlank(mirrorTypesetting.getId())
                && !Objects.equals(info.getId(), mirrorTypesetting.getId())) {
            domainTypesettingService.deleteTypesetting(mirrorTypesetting.getId());
            deletedIds.add(mirrorTypesetting.getId());
        }
        return new SingleLayoutReleaseResult(
                new ArrayList<>(productionPieceRollbackQuantity.keySet()), deletedIds);
    }

    private ReleaseLayoutResult buildReleaseLayoutResult(List<String> errorMessages,
                                                          List<String> releasedPieceIds,
                                                          List<String> deletedLayoutIds) {
        ReleaseLayoutResult result = new ReleaseLayoutResult();
        result.setSuccess(errorMessages.isEmpty());
        result.setMessage(errorMessages.isEmpty()
                ? "释放排版成功，删除排版记录 " + deletedLayoutIds.size() + " 条"
                : "释放排版完成，存在部分失败: " + String.join("；", errorMessages));
        result.setReleasedPieceCount(new LinkedHashSet<>(releasedPieceIds).size());
        result.setReleasedPieceIds(new ArrayList<>(new LinkedHashSet<>(releasedPieceIds)));
        result.setDeletedLayoutIds(deletedLayoutIds);
        return result;
    }

    private record SingleLayoutReleaseResult(List<String> releasedPieceIds, List<String> deletedLayoutIds) {
    }

    /**
     * 完全释放排版。与普通释放不同，本操作会沿印版 cell 递归到叶子零件，删除整棵印版树，
     * 并把每个叶子零件当前位于“待打印”或“打印中”节点的全部数量退回“待排版”。
     */
    public ReleaseLayoutResult completeReleaseLayout(List<String> typesettingIds) {
        if (typesettingIds == null || typesettingIds.isEmpty()) {
            throw new RuntimeException("排版ID列表不能为空");
        }

        List<String> operationLockKeys = typesettingIds.stream()
                .filter(StringUtils::isNotBlank)
                .flatMap(id -> buildTypesettingOperationLockKeys(domainTypesettingService.findById(id), id).stream())
                .distinct()
                .sorted()
                .toList();
        String operationLockToken = acquireOperationLocks(operationLockKeys, "排版记录正在处理中，暂时不能释放");
        try {
            return doCompleteReleaseLayout(typesettingIds);
        } finally {
            releaseOperationLocks(operationLockKeys, operationLockToken);
        }
    }

    private ReleaseLayoutResult doCompleteReleaseLayout(List<String> typesettingIds) {

        Map<String, TypesettingInfo> layoutsToDelete = new LinkedHashMap<>();
        Set<String> productionPieceIds = new LinkedHashSet<>();
        List<String> errorMessages = new ArrayList<>();
        for (String typesettingId : typesettingIds) {
            collectCompleteReleaseTargets(typesettingId, layoutsToDelete, productionPieceIds,
                    new LinkedHashSet<>(), errorMessages);
        }

        List<String> releasedPieceIds = new ArrayList<>();
        List<ProductionPiece> releasePieces = productionPieceService.findByProductionPieceIds(productionPieceIds);
        List<PieceQuantityTransfer> completeReleaseTransfers = new ArrayList<>();
        for (ProductionPiece piece : releasePieces) {
            if (piece == null || piece.getProcedureFlow() == null || piece.getProcedureFlow().getNodes() == null) {
                continue;
            }
            for (ProcedureFlowNode node : piece.getProcedureFlow().getNodes()) {
                if (node != null && ("待打印".equals(node.getNodeName()) || "打印中".equals(node.getNodeName()))
                        && StringUtils.isNotBlank(node.getNodeId()) && node.getPieceQuantity() != null
                        && node.getPieceQuantity() > 0) {
                    completeReleaseTransfers.add(new PieceQuantityTransfer(piece.getId(), node.getNodeId(),
                            "NODE_TYPESETTING", node.getPieceQuantity()));
                }
            }
            releasedPieceIds.add(piece.getId());
        }
        try {
            productionPieceService.transferPieceQuantitiesBetweenNodes(completeReleaseTransfers);
        } catch (Exception e) {
            errorMessages.add("批量回退工件失败: " + e.getMessage());
        }

        List<String> deletedLayoutIds = new ArrayList<>();
        List<TypesettingInfo> deleteOrder = new ArrayList<>(layoutsToDelete.values());
        Collections.reverse(deleteOrder);
        for (TypesettingInfo info : deleteOrder) {
            try {
                domainTypesettingService.deleteTypesetting(info.getId());
                deletedLayoutIds.add(info.getId());
            } catch (Exception e) {
                errorMessages.add("删除排版记录失败(" + info.getId() + "): " + e.getMessage());
            }
        }

        ReleaseLayoutResult result = new ReleaseLayoutResult();
        result.setSuccess(errorMessages.isEmpty());
        result.setMessage(errorMessages.isEmpty()
                ? "完全释放排版成功，删除排版记录 " + deletedLayoutIds.size() + " 条"
                : "完全释放排版完成，存在部分失败: " + String.join("；", errorMessages));
        result.setReleasedPieceCount(releasedPieceIds.size());
        result.setReleasedPieceIds(releasedPieceIds);
        result.setDeletedLayoutIds(deletedLayoutIds);
        return result;
    }

    private void collectCompleteReleaseTargets(String typesettingId,
                                               Map<String, TypesettingInfo> layoutsToDelete,
                                               Set<String> productionPieceIds,
                                               Set<String> visitingIds,
                                               List<String> errorMessages) {
        if (StringUtils.isBlank(typesettingId) || layoutsToDelete.containsKey(typesettingId)) {
            return;
        }
        if (!visitingIds.add(typesettingId)) {
            errorMessages.add("印版引用存在循环: " + typesettingId);
            return;
        }
        TypesettingInfo info = domainTypesettingService.findById(typesettingId);
        if (info == null || StringUtils.isBlank(info.getId())) {
            errorMessages.add("排版记录不存在: " + typesettingId);
            visitingIds.remove(typesettingId);
            return;
        }
        if (Boolean.TRUE.equals(info.getNestingFailed())) {
            throw new IllegalArgumentException("算法回调失败的印版请使用普通释放排版：" + typesettingId);
        }
        if (TypesettingStatus.isLayoutInProgress(info.getStatus())) {
            errorMessages.add("印版正在排版，无法完全释放: " + typesettingId);
            visitingIds.remove(typesettingId);
            return;
        }
        layoutsToDelete.put(info.getId(), info);
        for (TypesettingSourceCell cell : info.getTypesettingCells() == null
                ? Collections.<TypesettingSourceCell>emptyList() : info.getTypesettingCells()) {
            if (cell == null || StringUtils.isBlank(cell.getSourceId())) {
                continue;
            }
            if (TypesettingSourceType.PART.getCode().equals(cell.getSourceType())) {
                productionPieceIds.add(cell.getSourceId());
            } else if (TypesettingSourceType.TYPESETTING.getCode().equals(cell.getSourceType())) {
                collectCompleteReleaseTargets(cell.getSourceId(), layoutsToDelete, productionPieceIds,
                        visitingIds, errorMessages);
            }
        }
        TypesettingInfo mirror = findMirrorTypesettingInfo(info);
        if (mirror != null && StringUtils.isNotBlank(mirror.getId())) {
            collectCompleteReleaseTargets(mirror.getId(), layoutsToDelete, productionPieceIds,
                    visitingIds, errorMessages);
        }
        visitingIds.remove(typesettingId);
    }

    private TypesettingInfo findReleaseLayoutMirrorPair(TypesettingInfo info) {
        if (info == null || StringUtils.isBlank(info.getTypesettingId())) {
            return null;
        }
        String typesettingId = info.getTypesettingId();
        if (typesettingId.endsWith("-Mirror")) {
            String frontTypesettingId = typesettingId.substring(0, typesettingId.length() - "-Mirror".length());
            return findExactTypesettingByTypesettingIdAndTemplateCode(frontTypesettingId, info.getTemplateCode(), info.getId());
        }
        String mirrorTypesettingId = typesettingId + "-Mirror";
        return findExactTypesettingByTypesettingIdAndTemplateCode(mirrorTypesettingId, info.getTemplateCode(), info.getId());
    }

    private TypesettingInfo findExactTypesettingByTypesettingIdAndTemplateCode(String typesettingId,
                                                                               String templateCode,
                                                                               String excludedRecordId) {
        if (StringUtils.isBlank(typesettingId)) {
            return null;
        }
        List<TypesettingInfo> candidates = domainTypesettingService.findTypesettingListByTypesettingId(typesettingId);
        if (candidates == null || candidates.isEmpty()) {
            return null;
        }
        return candidates.stream()
                .filter(candidate -> candidate != null)
                .filter(candidate -> !Objects.equals(candidate.getId(), excludedRecordId))
                .filter(candidate -> Objects.equals(candidate.getTypesettingId(), typesettingId))
                .filter(candidate -> StringUtils.isBlank(templateCode) || Objects.equals(candidate.getTemplateCode(), templateCode))
                .findFirst()
                .orElse(null);
    }

    /**
     * 校验所有订单项的材料是否一致
     *
     * @return "PASS" 表示通过，否则返回错误信息
     */
    private String validateMaterials(List<ProductionPiece> productionPieces) {
        if (productionPieces.isEmpty()) {
            return "PASS";
        }

        MaterialConfig firstMaterial = productionPieces.get(0).getMaterialConfig();
        if (firstMaterial == null) {
            return "第一个零件的材料为空";
        }
        String firstMaterialName = getMaterialName(firstMaterial);
        if (StringUtils.isBlank(firstMaterialName)) {
            return "第一个零件的材料名称为空";
        }
        for (int i = 1; i < productionPieces.size(); i++) {
            MaterialConfig material = productionPieces.get(i).getMaterialConfig();
            if (material == null) {
                return "零件 " + productionPieces.get(i).getProductionPieceId() + " 的材料为空";
            }
            String materialName = getMaterialName(material);
            if (!Objects.equals(firstMaterialName, materialName)) {
                return "材料不一致：零件 " + productionPieces.get(0).getProductionPieceId() +
                        " 的材料为 " + firstMaterial.getMaterialSnapshot().getName() +
                        "，零件 " + productionPieces.get(i).getProductionPieceId() +
                        " 的材料为 " + material.getMaterialSnapshot().getName();
            }
        }

        return "PASS";
    }

    private String getMaterialName(MaterialConfig material) {
        if (material == null || material.getMaterialSnapshot() == null) {
            return null;
        }
        String name = material.getMaterialSnapshot().getName();
        if (name == null) {
            return null;
        }
        name = name.trim();
        return name.isEmpty() ? null : name;
    }

    /** 热升华来源不能混排，且只能选择大视觉排版；来源印版同样参与校验。 */
    String validateSublimationLayout(List<ProductionPiece> productionPieces,
                                     List<TypesettingInfo> typesettingInfos,
                                     String layoutMode) {
        List<ProcedureFlow> flows = new ArrayList<>();
        productionPieces.forEach(piece -> flows.add(piece.getProcedureFlow()));
        typesettingInfos.forEach(info -> flows.add(info.getProcedureFlow()));
        long sublimationCount = flows.stream()
                .filter(ProcedureFlowNodeMatcher::hasSublimationNode)
                .count();
        if (sublimationCount == 0) {
            return "PASS";
        }
        if (sublimationCount != flows.size()) {
            return "热升华零件不能与其他零件一起排版，所有来源必须拥有热升华工艺";
        }
        if (!TypesettingLayoutMode.LARGE_VISION_LAYOUT.getCode().equalsIgnoreCase(layoutMode)) {
            return "热升华零件只允许使用大视觉排版";
        }
        return "PASS";
    }

    /**
     * 非规范化首次排版全部由生产工件组成时，双面对裱类工艺不能与普通工件混排。
     *
     * <p>双面对裱类工艺的识别统一复用 {@link ProcedureFlowNodeMatcher}，包含“双面对裱”、
     * “覆双面”或“双面喷”（双面胶相关节点除外）。二次排版含印版来源时不执行此限制。</p>
     */
    private String validateDoubleSideMountingConsistency(List<ProductionPiece> productionPieces,
                                                         List<TypesettingInfo> typesettingInfos) {
        if (CollectionUtils.isEmpty(productionPieces) || !CollectionUtils.isEmpty(typesettingInfos)) {
            return "PASS";
        }
        boolean hasDoubleSideMounting = productionPieces.stream()
                .filter(Objects::nonNull)
                .anyMatch(piece -> ProcedureFlowNodeMatcher.hasDoubleSideMountingNode(piece.getProcedureFlow()));
        if (!hasDoubleSideMounting) {
            return "PASS";
        }
        boolean allHaveAnyDoubleSideMounting = productionPieces.stream()
                .filter(Objects::nonNull)
                .allMatch(piece -> ProcedureFlowNodeMatcher.hasDoubleSideMountingNode(piece.getProcedureFlow()));
        if (allHaveAnyDoubleSideMounting) {
            return "PASS";
        }
        return productionPieces.stream()
                .filter(Objects::nonNull)
                .filter(piece -> !ProcedureFlowNodeMatcher.hasDoubleSideMountingNode(piece.getProcedureFlow()))
                .findFirst()
                .map(piece -> piece.getProductionPieceId() + "不包含双面对裱、覆双面、双面喷中的任一工艺，不能一起排版")
                .orElse("PASS");
    }

    /**
     * 校验特殊工艺参数一致性。
     *
     * <p>双面对裱/覆双面的工艺参数由“反面相同画面”或“反面不同画面”承载，
     * 其自身节点允许无参数，因此这里只校验仍要求自身携带参数的覆板工艺。</p>
     *
     * @param productionPieces 生产工件列表
     * @return "PASS" 表示通过，否则返回错误信息
     */
    private String validateSpecialProcedureMaterials(List<ProductionPiece> productionPieces) {
        String benchmarkParamsSignature = null;
        String benchmarkPieceId = null;
        String benchmarkNodeName = null;

        for (ProductionPiece piece : productionPieces) {
            if (piece.getProcedureFlow() == null || piece.getProcedureFlow().getNodes() == null) {
                continue;
            }

            for (ProcedureFlowNode node : piece.getProcedureFlow().getNodes()) {
                if (!isSpecialProcedureNode(node)) {
                    continue;
                }

                String paramsSignature = buildParamConfigsSignature(node);
                if (StringUtils.isBlank(paramsSignature)) {
                    return "生产工件 " + piece.getProductionPieceId() + " 的工序 " + node.getNodeName() + " 参数为空";
                }

                if (benchmarkParamsSignature == null) {
                    benchmarkParamsSignature = paramsSignature;
                    benchmarkPieceId = piece.getProductionPieceId();
                    benchmarkNodeName = node.getNodeName();
                    continue;
                }

                if (!benchmarkParamsSignature.equals(paramsSignature)) {
                    return "特殊工序参数不一致：零件 " + benchmarkPieceId + " 的工序 " + benchmarkNodeName +
                            " 与零件 " + piece.getProductionPieceId() + " 的工序 " + node.getNodeName() + " 参数不一致";
                }
            }
        }

        return "PASS";
    }

    /**
     * 镜像排版 SVG 不需要携带拼接预处理写入正面 mask 的 mark。
     *
     * <p>带 marks 的工件会以重写后的 mask SVG 参与排版，算法生成 nestedMirrorSvg 时会把这些
     * super-width/adhesive/photo/board-cover/inkjet/seamless/panel splice 标识一起带入。
     * 这里在回调落库前清理这些拼接 mark，并上传一份干净的 nestedMirrorSvg 供后续 -Mirror 印版使用。</p>
     */
    private String removeSpliceMarksFromNestedMirrorSvg(String nestedMirrorSvg, TypesettingInfo typesettingInfo) {
        if (StringUtils.isBlank(nestedMirrorSvg)) {
            return nestedMirrorSvg;
        }
        try {
            String completeUrl = buildCompleteOssUrl(nestedMirrorSvg);
            byte[] svgBytes = restTemplate.getForObject(URI.create(completeUrl), byte[].class);
            if (svgBytes == null || svgBytes.length == 0) {
                if (isSublimationTypesetting(typesettingInfo)) {
                    throw new IllegalStateException("热升华反面排版 SVG 为空");
                }
                return nestedMirrorSvg;
            }
            String svgContent = new String(svgBytes, StandardCharsets.UTF_8);
            return com.mes.application.command.graphics.RemoteGraphics.cleanNestedMirrorSvg(
                    nestedMirrorSvg, svgContent, isSublimationTypesetting(typesettingInfo));
        } catch (Exception e) {
            if (isSublimationTypesetting(typesettingInfo)) {
                throw new IllegalStateException("清理热升华反面排版 mark 失败", e);
            }
            log.warn("清理 nestedMirrorSvg 拼接 mark 失败，继续使用原始 mirror SVG: typesettingId={}, nestedMirrorSvg={}, error={}",
                    typesettingInfo == null ? null : typesettingInfo.getTypesettingId(), nestedMirrorSvg, e.getMessage());
            return nestedMirrorSvg;
        }
    }

    private boolean isSpecialProcedureNode(ProcedureFlowNode node) {
        return node != null && "覆板".equals(node.getNodeName());
    }

    private String buildParamConfigsSignature(ProcedureFlowNode node) {
        if (node == null || node.getParamConfigs() == null || node.getParamConfigs().isEmpty()) {
            return null;
        }

        StringBuilder builder = new StringBuilder();
        for (com.piliofpala.craftstudio.shared.application.product.mtoproduct.dto.MTOProductSpecDTO.ProcessParamConfigDTO paramConfig : node.getParamConfigs()) {
            if (paramConfig == null || paramConfig.getParam() == null) {
                continue;
            }
            Object param = paramConfig.getParam();
            Object paramId = invokeNoArgMethod(param, "getParamId");
            Object value = invokeNoArgMethod(param, "getValue");
            builder.append(paramId == null ? "unknown" : paramId)
                    .append("=")
                    .append(value == null ? "null" : String.valueOf(value))
                    .append(";");
        }

        return builder.length() == 0 ? null : builder.toString();
    }

    private Object invokeNoArgMethod(Object target, String methodName) {
        try {
            return target.getClass().getMethod(methodName).invoke(target);
        } catch (Exception ignored) {
            return null;
        }
    }


    /**
     * 排版算法回调方法
     * @param response 排版算法响应
     */
    public void handleNestingCallback(NestingResponse response) {
        applyNestingCallback(response, false, null);
    }

    public void handleNormalizedNestingCallback(NestingResponse response) {
        applyNestingCallback(response, true, null);
    }

    /** 仅在本次确实应用了回调时返回 true，防止迟到的相反结果产生新通知。 */
    public boolean applyNestingCallback(NestingResponse response, boolean normalizedOnly, String factory) {
        if (normalizedOnly && (response == null || !isResultLayoutId(response.getId()))) {
            throw new IllegalArgumentException("规范化排版回调缺少有效的排版结果批次 ID");
        }
        if (response == null || StringUtils.isBlank(response.getId())) {
            throw new RuntimeException("回调参数无效");
        }
        String status = StringUtils.lowerCase(StringUtils.trimToEmpty(response.getStatus()), Locale.ROOT);
        if (!Set.of("success", "failed", "failure", "fail", "error", "rejected").contains(status)
                && StringUtils.isBlank(response.getError())) {
            throw new IllegalArgumentException("排版回调缺少有效的算法结果");
        }
        response.setStatus(status);
        String typesettingId = response.getId();
        List<String> callbackLockKeys = Collections.singletonList(buildNestingCallbackLockKey(typesettingId));
        String callbackLockToken = acquireOperationLocks(callbackLockKeys, "排版算法回调正在处理中，请稍后重试");
        try {
            return doHandleNestingCallback(response, typesettingId, normalizedOnly, factory);
        } finally {
            releaseOperationLocks(callbackLockKeys, callbackLockToken);
        }
    }

    private boolean doHandleNestingCallback(NestingResponse response, String typesettingId, boolean normalizedOnly, String factory) {
        boolean resultWorkflow = isResultLayoutId(typesettingId);
        if (resultWorkflow) {
            log.info("开始处理排版结果回调，typesettingId={}, graphicsTaskId={}, algorithmStatus={}",
                    typesettingId, RemoteGraphics.workflowId(), response.getStatus());
        }
        List<TypesettingInfo> typesettingInfos = waitForTypesettingRecords(typesettingId);
        if (typesettingInfos == null || typesettingInfos.isEmpty()) {
            log.warn("排版算法回调找不到排版记录，typesettingId={}, graphicsTaskId={}",
                    typesettingId, RemoteGraphics.workflowId());
            throw new RuntimeException("排版信息不存在：" + typesettingId);
        }
        if (factory != null && typesettingInfos.stream().anyMatch(info ->
                !factory.equals(info.getManufacturerMetaId()) || !typesettingId.equals(info.getTypesettingId()))) {
            throw new IllegalArgumentException("回调工厂或印版编号不匹配");
        }
        TypesettingInfo baseTypesettingInfo = typesettingInfos.get(0);
        boolean normalizedResult = baseTypesettingInfo instanceof TypesettingResultInfo
                && TypesettingLayoutMode.NORMALIZED_SHAPED_TYPESETTING.getCode().equals(baseTypesettingInfo.getLayoutMode());
        if (normalizedOnly && !normalizedResult) {
            throw new IllegalArgumentException("回调批次不是规范化排版结果：" + typesettingId);
        }
        boolean autoLayout = normalizedResult && StringUtils.isNotBlank(((TypesettingResultInfo) baseTypesettingInfo).getOrderId());
        if (isNestingCallbackAlreadyHandled(typesettingInfos)) {
            if (autoLayout && "success".equals(response.getStatus())
                    && typesettingInfos.stream().noneMatch(info -> TypesettingStatus.FAILED.getCode().equals(info.getStatus()))) {
                submitNormalizedFormeJobs(typesettingInfos);
            }
            log.info("忽略重复的排版算法回调，typesettingId={}, statuses={}", typesettingId,
                    typesettingInfos.stream().filter(Objects::nonNull).map(TypesettingInfo::getStatus).distinct().toList());
            return false;
        }

        if (autoLayout) {
            // 自动排版先保存副版，主版作为整批结果保存完成的标记。
            baseTypesettingInfo = typesettingInfos.stream()
                    .filter(info -> TypesettingStatus.IN_PROGRESS.getCode().equals(info.getStatus()))
                    .findFirst().orElse(baseTypesettingInfo);
        }
        List<TypesettingResultInfo> autoLayoutBoards = new ArrayList<>();
        boolean savingAutoLayoutBatch = false;
        try {
            if ("success".equals(response.getStatus())) {
                List<NestingResponse.Result> results = response.getResults();
                if (results == null || results.isEmpty()) {
                    throw new RuntimeException("排版回调成功但未返回结果");
                }
                // 将第一条结果落在原记录上，后续结果新增记录，使用同一个 typesettingId
                int total = results.size();
                List<NormalizedBoard> normalizedBoards = new ArrayList<>();
                List<List<TypesettingSourceCell>> usedCellsByResult = new ArrayList<>(total);
                LayoutConfirmRequest cachedRequest = getCachedLayoutConfirmRequest(typesettingId);
                Set<String> mirrored = autoLayout && baseTypesettingInfo.getTypesettingCells() != null
                        ? baseTypesettingInfo.getTypesettingCells().stream()
                        .filter(cell -> Boolean.TRUE.equals(cell.getMirrorRequired()))
                        .map(TypesettingSourceCell::getSourceId).collect(Collectors.toSet()) : Set.of();
                boolean taskHaveBlood = false;
                for (NestingResponse.Result callbackResult : results) {
                    // 单结果不会发生来源拆分，toLayout 初次落库的 cells 已经是最终关系。
                    // 不再从 nestedSvg 反解析并回写，避免解析失败或内部 ID 误匹配时修改原 cells。
                    List<TypesettingSourceCell> usedCells;
                    if (normalizedResult) {
                        NestingSvgData svg = readNestingSvg(total == 1 ? null : cachedRequest, callbackResult.getNestedSvg(), true);
                        normalizedBoards.add(classifyNormalizedBoard(callbackResult, svg.size()));
                        usedCells = total == 1 ? baseTypesettingInfo.getTypesettingCells() : svg.sourceCells();
                    } else if (total == 1) {
                        usedCells = baseTypesettingInfo.getTypesettingCells();
                    } else {
                        usedCells = extractUsedSourceCells(cachedRequest, callbackResult.getNestedSvg());
                    }
                    usedCellsByResult.add(usedCells);
                    if (Boolean.TRUE.equals(resolveCallbackResultHaveBlood(callbackResult, usedCells, cachedRequest))) {
                        taskHaveBlood = true;
                    }
                }
                if (!mirrored.isEmpty()) {
                    validateMirrorResults(results, usedCellsByResult, mirrored);
                }
                for (int i = 0; i < total; i++) {
                    NestingResponse.Result callbackResult = results.get(i);
                    List<TypesettingSourceCell> usedCells = usedCellsByResult.get(i);
                    String templateCode = buildTemplateCode(i + 1, total);
                    TypesettingElement element = new TypesettingElement();
                    element.setNestedSvg(buildCompleteOssUrl(callbackResult.getNestedSvg()));
                    String nestedMirrorSvg = StringUtils.isNotBlank(callbackResult.getNestedMirrorSvg())
                            ? callbackResult.getNestedMirrorSvg()
                            : callbackResult.getMirrorNestedSvg();
                    if (StringUtils.isNotBlank(nestedMirrorSvg)) {
                        String mirrorPath = normalizedResult ? nestedMirrorSvg
                                : removeSpliceMarksFromNestedMirrorSvg(nestedMirrorSvg, baseTypesettingInfo);
                        element.setNestedMirrorSvg(buildCompleteOssUrl(mirrorPath));
                    }
                    element.setUtilization(callbackResult.getUtilization());
                    if (callbackResult.getContainerSize() != null) {
                        element.setWidth(callbackResult.getContainerSize().getWidth());
                        element.setHeight(callbackResult.getContainerSize().getHeight());
                    } else if (callbackResult.getWidth() != null || callbackResult.getHeight() != null) {
                        element.setWidth(callbackResult.getWidth());
                        element.setHeight(callbackResult.getHeight());
                    }
                    if (callbackResult.getGridLines() != null) {
                        element.setGridLines(new TypesettingElement.GridLines(
                                callbackResult.getGridLines().getXs(),
                                callbackResult.getGridLines().getYs()
                        ));
                    }
                    TypesettingInfo result = i == 0 ? baseTypesettingInfo : cloneForCallback(baseTypesettingInfo);
                    if (normalizedResult && result instanceof TypesettingResultInfo resultInfo) {
                        NormalizedBoard board = normalizedBoards.get(i);
                        resultInfo.setBoardType(board.type());
                        resultInfo.setSingleBoard(((TypesettingResultInfo) baseTypesettingInfo).getSingleBoard());
                        element.setHeight(board.height());
                        if (autoLayout && isPositiveDimension(board.width())) {
                            element.setWidth(board.width());
                        }
                    }
                    result.setStatus(TypesettingStatus.CONFIRMING.getCode());
                    if (shouldUpdateCallbackSourceCells(total, usedCells)) {
                        result.setTypesettingCells(usedCells);
                    }
                    result.setHaveBlood(taskHaveBlood);
                    result.setTemplateCode(templateCode);
                    if (autoLayout && result instanceof TypesettingResultInfo resultInfo) {
                        TypesettingResultInfo orderLayout = (TypesettingResultInfo) baseTypesettingInfo;
                        resultInfo.setOrderId(orderLayout.getOrderId());
                        resultInfo.setManufacturerMetaId(orderLayout.getManufacturerMetaId());
                        resultInfo.setIsUrgent(orderLayout.getIsUrgent());
                        resultInfo.setMarks(orderLayout.getMarks());
                        if (FULL_BOARD.equals(resultInfo.getBoardType())) {
                            resultInfo.setStatus(TypesettingResultStatus.PENDING_FORME.getCode());
                        } else if (REMAINDER_BOARD.equals(resultInfo.getBoardType())) {
                            resultInfo.setStatus(TypesettingResultStatus.PENDING_GANGING.getCode());
                            resultInfo.setPendingGangingSince(new Date());
                        }
                        resultInfo.setElement(mergeElementKeepingSize(resultInfo.getElement(), element));
                        autoLayoutBoards.add(resultInfo);
                        continue;
                    }
                    if (i == 0) {
                        result.setElement(mergeElementKeepingSize(result.getElement(), element));
                        domainTypesettingService.updateTypesetting(result);
                    } else {
                        result.setId(null);
                        result.setManufacturerMetaId(baseTypesettingInfo.getManufacturerMetaId());
                        result.setElement(element);
                        domainTypesettingService.addTypesetting(result);
                    }
                    if (normalizedResult && result instanceof TypesettingResultInfo resultInfo) {
                        logPersistedNormalizedBoard(resultInfo);
                    }
                }
                if (autoLayout) {
                    String manufacturerMetaId = baseTypesettingInfo.getManufacturerMetaId();
                    NormalizedBoardPacking.assign(autoLayoutBoards, typesettingInfos,
                            () -> typesettingSequencePoolService.nextSequence(
                                    manufacturerMetaId, TypesettingSequenceUsageType.NORMALIZED_PARCEL_NUMBER),
                            parcel -> packagingBoxService.requireIdBySize(manufacturerMetaId,
                                    parcel.lengthMm(), parcel.widthMm(), parcel.heightMm()),
                            () -> packagingBoxService.findActiveByHeight(manufacturerMetaId, BoardPacking.SINGLE_BOX_HEIGHT_MM));
                    savingAutoLayoutBatch = true;
                    persistAutoLayoutBoards(typesettingInfos, autoLayoutBoards);
                }
                if (resultWorkflow) {
                    log.info("排版结果回调处理完成，typesettingId={}, graphicsTaskId={}, resultCount={}",
                            typesettingId, RemoteGraphics.workflowId(), total);
                }
            } else {
                markTypesettingsFailed(typesettingInfos,
                        StringUtils.isNotBlank(response.getError()) ? response.getError() : "排版异步生成失败");
                log.warn("排版算法返回失败，已标记排版记录，typesettingId={}, graphicsTaskId={}, algorithmStatus={}",
                        typesettingId, RemoteGraphics.workflowId(), response.getStatus());
            }
        } catch (Exception e) {
            String failureReason = "排版回调处理异常：" + resolveExceptionMessage(e);
            log.error("处理排版算法回调异常，typesettingId={}, graphicsTaskId={}",
                    typesettingId, RemoteGraphics.workflowId(), e);
            if (!savingAutoLayoutBatch) {
                markTypesettingsFailed(typesettingInfos, failureReason);
            }
            throw new RuntimeException(failureReason, e);
        }
        // 先让整批残版状态对制版回调可见，再逐个提交满版图形工作流。
        submitNormalizedFormeJobs(autoLayoutBoards);
        return true;
    }

    static void validateMirrorResults(List<NestingResponse.Result> results, List<List<TypesettingSourceCell>> boards,
                                      Set<String> mirrored) {
        Set<String> missing = new HashSet<>(mirrored);
        for (int i = 0; i < boards.size(); i++) {
            List<TypesettingSourceCell> cells = boards.get(i);
            if (CollectionUtils.isEmpty(cells)) {
                throw new IllegalArgumentException("无法核对双面排版的来源零件，第 " + (i + 1) + " 版");
            }
            for (TypesettingSourceCell cell : cells) {
                boolean required = mirrored.contains(cell.getSourceId());
                cell.setMirrorRequired(required);
                if (required) {
                    missing.remove(cell.getSourceId());
                    NestingResponse.Result board = results.get(i);
                    if (StringUtils.isAllBlank(board.getNestedMirrorSvg(), board.getMirrorNestedSvg())) {
                        throw new IllegalArgumentException("双面零件所在版缺少反面 SVG：" + cell.getSourceId());
                    }
                }
            }
        }
        if (!missing.isEmpty()) {
            throw new IllegalArgumentException("未找到双面零件的排版结果：" + missing);
        }
    }

    private void persistAutoLayoutBoards(List<TypesettingInfo> existing, List<TypesettingResultInfo> boards) {
        Map<String, TypesettingInfo> existingByTemplate = existing.stream()
                .filter(info -> StringUtils.isNotBlank(info.getTemplateCode()))
                .collect(Collectors.toMap(TypesettingInfo::getTemplateCode, Function.identity(), (first, second) -> first));
        for (TypesettingResultInfo board : boards.subList(1, boards.size())) {
            TypesettingInfo previous = existingByTemplate.get(board.getTemplateCode());
            if (previous == null) {
                TypesettingInfo saved = domainTypesettingService.addTypesetting(board);
                board.setId(saved.getId());
            } else {
                board.setId(previous.getId());
                board.setCreateTime(previous.getCreateTime());
                domainTypesettingService.updateTypesetting(board);
            }
            logPersistedNormalizedBoard(board);
        }
        TypesettingResultInfo first = boards.getFirst();
        domainTypesettingService.updateTypesetting(first);
        logPersistedNormalizedBoard(first);
    }

    private void logPersistedNormalizedBoard(TypesettingResultInfo board) {
        log.info("规范化排版板型已落库，typesettingId={}, templateCode={}, boardType={}, height={}, status={}",
                board.getTypesettingId(), board.getTemplateCode(), board.getBoardType(),
                board.getElement().getHeight(), board.getStatus());
    }

    private void submitNormalizedFormeJobs(Collection<? extends TypesettingInfo> boards) {
        RuntimeException lastFailure = null;
        for (TypesettingInfo board : boards) {
            if (!TypesettingResultStatus.PENDING_FORME.getCode().equals(board.getStatus())) {
                continue;
            }
            try {
                var job = graphicsWorkflowService.submit(GraphicsWorkflowService.NORMALIZED_FORME,
                        Map.of("id", board.getId()), "normalized-forme:" + board.getId());
                log.info("规范化制版任务已入队，typesettingId={}, resultId={}, graphicsTaskId={}",
                        board.getTypesettingId(), board.getId(), job.id());
            } catch (RuntimeException e) {
                lastFailure = e;
                log.error("规范化制版任务入队失败，typesettingId={}, resultId={}",
                        board.getTypesettingId(), board.getId(), e);
            }
        }
        if (lastFailure != null) {
            throw new IllegalStateException("有规范化制版任务未能入队", lastFailure);
        }
    }

    private NormalizedBoard classifyNormalizedBoard(NestingResponse.Result result, SvgRootSize svgSize) {
        BigDecimal height = svgSize == null ? null : svgSize.height;
        if (!isPositiveDimension(height) && result.getContainerSize() != null) {
            height = result.getContainerSize().getHeight();
        }
        if (!isPositiveDimension(height)) {
            height = result.getHeight();
        }
        if (!isPositiveDimension(height)) {
            throw new IllegalArgumentException("规范化排版回调缺少有效的 SVG 高度");
        }
        boolean full = isNormalizedFullHeight(height);
        return new NormalizedBoard(full ? FULL_BOARD : REMAINDER_BOARD, height, svgSize == null ? null : svgSize.width);
    }

    private boolean isNormalizedFullHeight(BigDecimal height) {
        return NORMALIZED_BOARD_HEIGHTS_MM.stream()
                .anyMatch(standardHeight -> height.compareTo(BigDecimal.valueOf(standardHeight)) == 0);
    }

    private record NormalizedBoard(String type, BigDecimal height, BigDecimal width) {
    }

    /** 只有多结果回调成功解析出来源时才允许重分配 cells；失败时保留原值。 */
    private boolean shouldUpdateCallbackSourceCells(int resultCount, List<TypesettingSourceCell> resolvedCells) {
        return resultCount > 1 && !CollectionUtils.isEmpty(resolvedCells);
    }

    private boolean isNestingCallbackAlreadyHandled(Collection<TypesettingInfo> typesettingInfos) {
        return typesettingInfos != null && !typesettingInfos.isEmpty()
                && typesettingInfos.stream().filter(Objects::nonNull)
                .noneMatch(info -> TypesettingStatus.IN_PROGRESS.getCode().equals(info.getStatus()));
    }

    /**
     * 算法服务可能在 toLayout 完成初始排版记录落库前就发起回调。
     * 在这个很短的并发窗口内立即判定记录不存在，会丢失本次成功回调，
     * 并使新建印版一直停留在 in_progress。
     */
    private List<TypesettingInfo> waitForTypesettingRecords(String typesettingId) {
        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(NESTING_CALLBACK_RECORD_WAIT_MILLIS);
        List<TypesettingInfo> typesettingInfos;
        do {
            // 从主库按完整编号读取，防止迟到的回调写入已释放的记录或其他印版。
            typesettingInfos = domainTypesettingService.findByExactTypesettingIdFromPrimary(typesettingId);
            if (typesettingInfos != null && !typesettingInfos.isEmpty()) {
                return typesettingInfos;
            }
            try {
                TimeUnit.MILLISECONDS.sleep(NESTING_CALLBACK_RECORD_POLL_MILLIS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("等待排版信息落库时被中断：" + typesettingId, e);
            }
        } while (System.nanoTime() < deadline);
        return typesettingInfos;
    }


    private TypesettingElement mergeElementKeepingSize(TypesettingElement oldElement, TypesettingElement newElement) {
        if (newElement == null) {
            return oldElement;
        }
        if (oldElement == null) {
            return newElement;
        }
        if (newElement.getWidth() == null) {
            newElement.setWidth(oldElement.getWidth());
        }
        if (newElement.getHeight() == null) {
            newElement.setHeight(oldElement.getHeight());
        }
        return newElement;
    }

    private Boolean resolveCallbackResultHaveBlood(NestingResponse.Result callbackResult,
                                                    List<TypesettingSourceCell> usedCells,
                                                    LayoutConfirmRequest cachedRequest) {
        if (callbackResult != null && callbackResult.getHaveBlood() != null) {
            return callbackResult.getHaveBlood();
        }
        Boolean cachedHaveBlood = resolveCachedHaveBlood(usedCells, cachedRequest);
        if (cachedHaveBlood != null) {
            return cachedHaveBlood;
        }
        return hasBloodInTypesettingCells(usedCells, new HashSet<>());
    }

    /**
     * Reads the source blood snapshot persisted by toLayout. Returning null is intentional:
     * callbacks for cache entries created before this field existed must retain the database fallback.
     */
    private Boolean resolveCachedHaveBlood(List<TypesettingSourceCell> usedCells, LayoutConfirmRequest cachedRequest) {
        if (usedCells == null || usedCells.isEmpty() || cachedRequest == null
                || CollectionUtils.isEmpty(cachedRequest.getTypesettingCells())) {
            return null;
        }
        Map<String, Boolean> bloodBySource = new HashMap<>();
        for (TypesettingProductionPieceVO cachedCell : cachedRequest.getTypesettingCells()) {
            if (cachedCell == null || StringUtils.isBlank(cachedCell.getSourceType())
                    || StringUtils.isBlank(cachedCell.getSourceId()) || cachedCell.getHaveBlood() == null) {
                continue;
            }
            bloodBySource.put(cachedCell.getSourceType() + ":" + cachedCell.getSourceId(), cachedCell.getHaveBlood());
        }
        boolean matchedSource = false;
        for (TypesettingSourceCell usedCell : usedCells) {
            if (usedCell == null || StringUtils.isBlank(usedCell.getSourceType())
                    || StringUtils.isBlank(usedCell.getSourceId())) {
                continue;
            }
            String sourceKey = usedCell.getSourceType() + ":" + usedCell.getSourceId();
            if (!bloodBySource.containsKey(sourceKey)) {
                return null;
            }
            matchedSource = true;
            if (Boolean.TRUE.equals(bloodBySource.get(sourceKey))) {
                return true;
            }
        }
        return matchedSource ? false : null;
    }

    private boolean hasBloodInTypesettingCells(List<TypesettingSourceCell> usedCells, Set<String> visitedTypesettingIds) {
        if (usedCells == null || usedCells.isEmpty()) {
            return false;
        }
        for (TypesettingSourceCell cell : usedCells) {
            if (cell == null || StringUtils.isBlank(cell.getSourceType()) || StringUtils.isBlank(cell.getSourceId())) {
                continue;
            }
            if (TypesettingSourceType.PART.getCode().equals(cell.getSourceType())) {
                ProductionPiece piece = productionPieceService.findById(cell.getSourceId());
                if (isBloodPieceByCoordinates(piece)) {
                    return true;
                }
                continue;
            }
            if (!TypesettingSourceType.TYPESETTING.getCode().equals(cell.getSourceType())) {
                continue;
            }
            if (!visitedTypesettingIds.add(cell.getSourceId())) {
                continue;
            }
            TypesettingInfo sourceTypesetting = domainTypesettingService.findById(cell.getSourceId());
            if (sourceTypesetting == null) {
                continue;
            }
            if (Boolean.TRUE.equals(sourceTypesetting.getHaveBlood())) {
                return true;
            }
            if (hasBloodInTypesettingCells(sourceTypesetting.getTypesettingCells(), visitedTypesettingIds)) {
                return true;
            }
        }
        return false;
    }

    private String buildTemplateCode(int current, int total) {
        if (total <= 0) {
            total = 1;
        }
        if (current <= 0) {
            current = 1;
        }
        if (current > total) {
            current = total;
        }
        return current + "/" + total;
    }
    private TypesettingInfo cloneForCallback(TypesettingInfo source) {
        TypesettingInfo target = source instanceof TypesettingResultInfo ? new TypesettingResultInfo() : new TypesettingInfo();
        target.setTypesettingId(source.getTypesettingId());
        target.setMaterialConfig(source.getMaterialConfig());
        target.setMaterialConfigs(source.getMaterialConfigs());
        target.setProcessingFlow(source.getProcessingFlow());
        target.setQuantity(source.getQuantity());
        target.setLeaveQuantity(source.getLeaveQuantity());
        target.setTypesettingCells(source.getTypesettingCells());
        target.setProcedureFlow(source.getProcedureFlow());
        target.setRemark(source.getRemark());
        target.setMaskSvg(source.getMaskSvg());
        target.setLayoutMode(source.getLayoutMode());
        target.setLayoutCategory(source.getLayoutCategory());
        target.setRequireJsonFile(source.getRequireJsonFile());
        target.setRequirePltFile(source.getRequirePltFile());
        target.setRequireSvgFile(source.getRequireSvgFile());
        target.setCodeGenerateType(source.getCodeGenerateType());
        target.setTempCodeFormat(source.getTempCodeFormat());
        target.setAnchorPointShape(source.getAnchorPointShape());
        target.setTemplateCode(source.getTemplateCode());
        return target;
    }

    private String resolveProcessingFlowFromOrderItem(List<ProductionPiece> productionPieces, List<TypesettingInfo> typesettingInfos) {
        if (productionPieces != null) {
            for (ProductionPiece piece : productionPieces) {
                if (piece != null && StringUtils.isNotBlank(piece.getProcessingFlow())) {
                    return piece.getProcessingFlow();
                }
            }
        }
        if (typesettingInfos != null) {
            for (TypesettingInfo info : typesettingInfos) {
                if (info != null && StringUtils.isNotBlank(info.getProcessingFlow())) {
                    return info.getProcessingFlow();
                }
            }
        }
        return null;
    }

    /** 保留双面及热升华工艺描述，确保结构化节点在文本工艺流中也有对应项。 */
    private String appendDoubleSideProcessingFlow(String processingFlow,
                                                  List<ProductionPiece> productionPieces,
                                                  List<TypesettingInfo> typesettingInfos,
                                                  ProcedureFlow procedureFlow) {
        List<String> sourceFlows = new ArrayList<>();
        if (productionPieces != null) {
            productionPieces.stream().filter(Objects::nonNull).map(ProductionPiece::getProcessingFlow)
                    .filter(StringUtils::isNotBlank).forEach(sourceFlows::add);
        }
        if (typesettingInfos != null) {
            typesettingInfos.stream().filter(Objects::nonNull).map(TypesettingInfo::getProcessingFlow)
                    .filter(StringUtils::isNotBlank).forEach(sourceFlows::add);
        }
        List<String> segments = new ArrayList<>();
        if (StringUtils.isNotBlank(processingFlow)) {
            segments.addAll(Arrays.asList(processingFlow.split("-")));
        }
        for (String sourceFlow : sourceFlows) {
            for (String segment : sourceFlow.split("-")) {
                if (ProcedureFlowNodeMatcher.isDoubleSideMountingNodeName(segment)
                        && segments.stream().noneMatch(existing -> existing.trim().equals(segment.trim()))) {
                    segments.add(segment);
                }
            }
        }
        if (procedureFlow != null && procedureFlow.getNodes() != null) {
            for (ProcedureFlowNode node : procedureFlow.getNodes()) {
                if (isRetainedPlateProcedureNode(procedureFlow, node)
                        && segments.stream().noneMatch(segment -> segment.contains(node.getNodeName()))) {
                    segments.add(node.getNodeName());
                }
            }
        }
        return segments.isEmpty() ? processingFlow : String.join("-", segments);
    }

    private void validateNoSecondaryTypesettingCells(TypesettingInfo typesettingInfo) {
        if (typesettingInfo == null || typesettingInfo.getTypesettingCells() == null) {
            return;
        }
        for (TypesettingSourceCell cell : typesettingInfo.getTypesettingCells()) {
            if (cell != null && TypesettingSourceType.TYPESETTING.getCode().equals(cell.getSourceType())) {
                throw new IllegalArgumentException("该印版已是二次排版生成的印版，不能继续排版");
            }
        }
    }


    /**
     * 校验并构建新的排版工序流。
     * 规则：
     * 1) 不能混排“覆膜”和“不覆膜”；
     * 2) 如果存在“覆膜”，其 paramConfigs 必须一致；
     * 3) 如果存在“覆板”，其 paramConfigs 也必须一致；
     * 4) 校验通过后，按节点顺序提取所有来源工序流的最长公共前缀；
     * 5) 如果本次所有来源都包含“覆膜”、“不覆膜”或“覆板”工艺，则生成的排版工序流必须保留对应节点；
     * 6) 保留双面对裱类节点及热升华/反面画面节点，避免公共前缀截断后丢失下发限制或反面生成条件。
     */
    private ProcedureFlow validateAndBuildCommonProcedureFlow(List<ProductionPiece> productionPieces, List<TypesettingInfo> typesettingInfos) {
        List<ProcedureFlow> procedureFlows = new ArrayList<>();
        if (productionPieces != null) {
            procedureFlows.addAll(productionPieces.stream().map(ProductionPiece::getProcedureFlow).filter(Objects::nonNull).collect(Collectors.toList()));
        }
        if (typesettingInfos != null) {
            procedureFlows.addAll(typesettingInfos.stream().map(TypesettingInfo::getProcedureFlow).filter(Objects::nonNull).collect(Collectors.toList()));
        }
        if (procedureFlows.isEmpty()) {
            return null;
        }

        // 覆膜场景：既要校验是否与“不覆膜”冲突，也要校验膜参数一致性
        validateNodeConsistency(procedureFlows, "覆膜", "不覆膜", true);
        // 覆板场景：只校验覆板参数一致性
        validateNodeConsistency(procedureFlows, "覆板", null, false);

        List<List<ProcedureFlowNode>> nodeLists = procedureFlows.stream()
                .map(ProcedureFlow::getNodes)
                .filter(Objects::nonNull)
                .collect(Collectors.toList());
        if (nodeLists.isEmpty()) {
            return null;
        }
        int minLen = nodeLists.stream().mapToInt(List::size).min().orElse(0);
        List<ProcedureFlowNode> commonNodes = new ArrayList<>();
        for (int i = 0; i < minLen; i++) {
            ProcedureFlowNode base = nodeLists.get(0).get(i);
            boolean allMatch = true;
            for (int j = 1; j < nodeLists.size(); j++) {
                ProcedureFlowNode candidate = nodeLists.get(j).get(i);
                if (!isSameNode(base, candidate)) {
                    allMatch = false;
                    break;
                }
            }
            if (!allMatch) {
                break;
            }
            commonNodes.add(base);
        }
        appendNodeIfAllProcedureFlowsHaveIt(commonNodes, procedureFlows, "覆膜");
        appendNodeIfAllProcedureFlowsHaveIt(commonNodes, procedureFlows, "不覆膜");
        appendNodeIfAllProcedureFlowsHaveIt(commonNodes, procedureFlows, "覆板");
        for (ProcedureFlow flow : procedureFlows) {
            if (flow.getNodes() == null) {
                continue;
            }
            for (ProcedureFlowNode node : flow.getNodes()) {
                if (isRetainedPlateProcedureNode(flow, node)
                        && commonNodes.stream().noneMatch(existing -> isSameNode(existing, node))) {
                    commonNodes.add(node);
                }
            }
        }
        if (commonNodes.isEmpty()) {
            return null;
        }
        ProcedureFlow result = new ProcedureFlow();
        result.setNodes(new ArrayList<>(commonNodes));
        result.setTotalNodes(commonNodes.size());
        return result;
    }

    private boolean isRetainedPlateProcedureNode(ProcedureFlow flow, ProcedureFlowNode node) {
        if (node == null || node.getNodeName() == null) return false;
        return ProcedureFlowNodeMatcher.isDoubleSideMountingNodeName(node.getNodeName())
                || (ProcedureFlowNodeMatcher.hasSublimationNode(flow)
                && (node.getNodeName().contains("热升华")
                || ProcedureFlowNodeMatcher.isSublimationBackImageNodeName(node.getNodeName())));
    }

    /**
     * 生成排版后仍需要保留所有来源共有的指定工序。
     *
     * <p>最长公共前缀可能在后道工序之前就结束，导致新印版的 procedureFlow 丢失覆膜、覆板等节点；
     * 当本次所有来源都包含指定工序时，补入第一个来源上的对应节点。若公共节点中已经
     * 包含该工序，则不重复添加。</p>
     */
    private void appendNodeIfAllProcedureFlowsHaveIt(List<ProcedureFlowNode> commonNodes,
                                                       List<ProcedureFlow> procedureFlows,
                                                       String nodeName) {
        if (commonNodes == null || CollectionUtils.isEmpty(procedureFlows) || StringUtils.isBlank(nodeName)) {
            return;
        }
        if (commonNodes.stream().anyMatch(node -> node != null && nodeName.equals(node.getNodeName()))) {
            return;
        }
        boolean allProcedureFlowsHaveNode = procedureFlows.stream()
                .allMatch(flow -> hasProcedureNode(flow, nodeName));
        if (!allProcedureFlowsHaveNode) {
            return;
        }
        procedureFlows.stream()
                .map(flow -> findProcedureNode(flow, nodeName))
                .filter(Objects::nonNull)
                .findFirst()
                .ifPresent(commonNodes::add);
    }

    private ProcedureFlowNode findProcedureNode(ProcedureFlow procedureFlow, String nodeName) {
        if (procedureFlow == null || procedureFlow.getNodes() == null || StringUtils.isBlank(nodeName)) {
            return null;
        }
        return procedureFlow.getNodes().stream()
                .filter(node -> node != null && nodeName.equals(node.getNodeName()))
                .findFirst()
                .orElse(null);
    }

    /**
     * 节点一致性校验。
     * @param positiveNode 需要校验参数一致性的节点（例如 覆膜/覆板）
     * @param negativeNode 与 positiveNode 互斥的节点（例如 不覆膜）
     * @param checkOpposite 是否需要执行互斥校验
     */
    private void validateNodeConsistency(List<ProcedureFlow> flows, String positiveNode, String negativeNode, boolean checkOpposite) {
        List<ProcedureFlowNode> positiveNodes = new ArrayList<>();
        boolean hasPositive = false;
        boolean hasNegative = false;
        for (ProcedureFlow flow : flows) {
            List<ProcedureFlowNode> nodes = flow.getNodes();
            if (nodes == null) {
                continue;
            }
            for (ProcedureFlowNode node : nodes) {
                if (positiveNode.equals(node.getNodeName())) {
                    hasPositive = true;
                    positiveNodes.add(node);
                }
                if (checkOpposite && negativeNode != null && negativeNode.equals(node.getNodeName())) {
                    hasNegative = true;
                }
            }
        }
        if (checkOpposite && hasPositive && hasNegative) {
            throw new IllegalArgumentException("当前排版单元同时存在“" + positiveNode + "”和“" + negativeNode + "”，不能一起排版");
        }
        if (hasPositive) {
            Set<String> signatures = positiveNodes.stream().map(this::buildParamConfigSignature).collect(Collectors.toSet());
            if (signatures.size() > 1) {
                throw new IllegalArgumentException("当前排版单元“" + positiveNode + "”参数不一致，不能一起排版");
            }
        }
    }

    /**
     * 生成参数签名：将 paramConfigs 的 param 序列化后排序拼接，
     * 用于判断同一工序（覆膜/覆板）是否为同一种配置。
     */
    private String buildParamConfigSignature(ProcedureFlowNode node) {
        if (node == null || node.getParamConfigs() == null || node.getParamConfigs().isEmpty()) {
            return "";
        }
        return node.getParamConfigs().stream()
                .map(cfg -> (cfg == null ? "" : JSON.toJSONString(cfg.getParam())))
                .sorted()
                .collect(Collectors.joining("|"));
    }

    /**
     * 判断两个工序节点是否可视为同一节点（当前按 nodeName 比较）。
     */
    private boolean isSameNode(ProcedureFlowNode left, ProcedureFlowNode right) {
        if (left == right) {
            return true;
        }
        if (left == null || right == null) {
            return false;
        }
        return Objects.equals(left.getNodeName(), right.getNodeName());
    }
    private String validateFilmConsistency(List<ProductionPiece> productionPieces, List<TypesettingInfo> typesettingInfos) {
        List<String> flows = new ArrayList<>();
        if (productionPieces != null) {
            flows.addAll(productionPieces.stream()
                    .map(ProductionPiece::getProcessingFlow)
                    .filter(StringUtils::isNotBlank)
                    .collect(Collectors.toList()));
        }
        if (typesettingInfos != null) {
            flows.addAll(typesettingInfos.stream()
                    .map(TypesettingInfo::getProcessingFlow)
                    .filter(StringUtils::isNotBlank)
                    .collect(Collectors.toList()));
        }
        if (flows.isEmpty()) {
            return "PASS";
        }
        boolean hasFilm = flows.stream()
                .flatMap(flow -> Arrays.stream(flow.split("-")))
                .map(String::trim)
                .anyMatch("覆膜"::equals);
        boolean hasNoFilm = flows.stream()
                .flatMap(flow -> Arrays.stream(flow.split("-")))
                .map(String::trim)
                .anyMatch("不覆膜"::equals);
        if (hasFilm && hasNoFilm) {
            return "当前排版单元包含“覆膜”和“不覆膜”，不能一起排版";
        }
        return "PASS";
    }

    private List<TypesettingSourceCell> toSourceCells(List<TypesettingProductionPieceVO> sourceCells) {
        if (sourceCells == null || sourceCells.isEmpty()) {
            return Collections.emptyList();
        }
        return sourceCells.stream()
                .filter(Objects::nonNull)
                .filter(cell -> StringUtils.isNotBlank(cell.getSourceType()) && StringUtils.isNotBlank(cell.getSourceId()))
                .map(cell -> {
                    TypesettingSourceCell sourceCell = new TypesettingSourceCell();
                    sourceCell.setSourceType(cell.getSourceType());
                    sourceCell.setSourceId(cell.getSourceId());
                    sourceCell.setOrderItemId(cell.getOrderItemId());
                    sourceCell.setQuantity(cell.getQuantity());
                    sourceCell.setIsRedo(cell.getIsRedo());
                    return sourceCell;
                })
                .collect(Collectors.toList());
    }

    private String resolvePieceNestingImg(ProductionPiece piece, boolean mirrorTypesettingTask) {
        if (StringUtils.isNotBlank(piece.getRouteImg())) {
            return piece.getRouteImg();
        }
        if (!mirrorTypesettingTask) {
            return piece.getTemplateCode();
        }
        if (piece.getMirrorConfigs() != null && !piece.getMirrorConfigs().isEmpty()) {
            MirrorConfig mirrorConfig = piece.getMirrorConfigs().get(0);
            if (mirrorConfig != null && StringUtils.isNotBlank(mirrorConfig.getImg())) {
                return mirrorConfig.getImg();
            }
        }
        return piece.getTemplateCode();
    }

    private List<TypesettingSourceCell> extractUsedSourceCells(String typesettingId, String nestedSvgUrl) {
        if (StringUtils.isBlank(typesettingId) || StringUtils.isBlank(nestedSvgUrl)) {
            return Collections.emptyList();
        }
        return extractUsedSourceCells(getCachedLayoutConfirmRequest(typesettingId), nestedSvgUrl);
    }

    private LayoutConfirmRequest getCachedLayoutConfirmRequest(String typesettingId) {
        if (StringUtils.isBlank(typesettingId)) {
            return null;
        }
        Object requestObj = redisTemplate.opsForValue().get(typesettingId);
        if (!(requestObj instanceof String)) {
            return null;
        }
        return JSON.parseObject((String) requestObj, LayoutConfirmRequest.class);
    }

    private List<TypesettingSourceCell> extractUsedSourceCells(LayoutConfirmRequest request, String nestedSvgUrl) {
        return readNestingSvg(request, nestedSvgUrl, false).sourceCells();
    }

    private record NestingSvgData(SvgRootSize size, List<TypesettingSourceCell> sourceCells) {}

    private NestingSvgData readNestingSvg(LayoutConfirmRequest request, String nestedSvgUrl, boolean readSize) {
        List<TypesettingProductionPieceVO> sourceCells = request == null || request.getTypesettingCells() == null
                ? List.of() : request.getTypesettingCells();
        if (StringUtils.isBlank(nestedSvgUrl) || (!readSize && sourceCells.isEmpty())) {
            return new NestingSvgData(null, List.of());
        }
        try {
            Set<String> sourceIds = sourceCells.stream().filter(Objects::nonNull)
                    .flatMap(cell -> Stream.of(cell.getId(), cell.getSourceId()))
                    .filter(StringUtils::isNotBlank)
                    .flatMap(id -> Stream.of(id, MARKED_NESTING_PREFIX + id))
                    .collect(Collectors.toSet());
            return scanNestedSvg(nestedSvgUrl, xml -> {
                SvgRootSize size = readSize ? readSvgRootDimensions(xml) : null;
                Map<String, Integer> counts = sourceIds.isEmpty() ? Map.of() : readSvgSourceCounts(xml, sourceIds);
                return new NestingSvgData(size, resolveUsedSourceCells(sourceCells, counts));
            });
        } catch (Exception e) {
            log.warn("解析 nestedSvg 失败: {}, error={}", nestedSvgUrl, e.getMessage());
            return new NestingSvgData(null, List.of());
        }
    }

    private List<TypesettingSourceCell> resolveUsedSourceCells(List<TypesettingProductionPieceVO> sourceCells,
                                                               Map<String, Integer> sourceIdCountMap) {
        Set<String> markedSourceCellKeys = resolveMarkedSourceCellKeys(sourceIdCountMap.keySet(), sourceCells);
        Map<String, TypesettingSourceCell> usedCellMap = new LinkedHashMap<>();
        for (Map.Entry<String, Integer> entry : sourceIdCountMap.entrySet()) {
            String sourceId = entry.getKey();
            TypesettingProductionPieceVO matchedCell = findMatchedSourceCell(sourceId, sourceCells);
            if (matchedCell == null || StringUtils.isBlank(matchedCell.getSourceType()) || StringUtils.isBlank(matchedCell.getSourceId())) {
                continue;
            }
            String sourceCellKey = buildSourceCellKey(matchedCell);
            if (markedSourceCellKeys.contains(sourceCellKey) && !isMarkedNestingElementId(sourceId)) {
                continue;
            }
            TypesettingSourceCell usedCell = usedCellMap.computeIfAbsent(sourceCellKey, key -> {
                return createUsedSourceCell(matchedCell);
            });
            usedCell.setQuantity((usedCell.getQuantity() == null ? 0 : usedCell.getQuantity()) + entry.getValue());
        }
        return new ArrayList<>(usedCellMap.values());
    }

    private Map<String, Integer> readSvgSourceCounts(XMLStreamReader xml, Set<String> sourceIds) throws XMLStreamException {
        Map<String, Integer> counts = new LinkedHashMap<>();
        while (xml.hasNext()) {
            if (xml.next() == XMLStreamConstants.START_ELEMENT) {
                String id = xml.getAttributeValue(null, "id");
                if (sourceIds.contains(id)) {
                    counts.merge(id, 1, Integer::sum);
                }
            }
        }
        return counts;
    }

    /**
     * 从 toLayout 请求快照创建回调使用的来源 cell。
     *
     * <p>存在拼接工艺的零件会携带 marks，并以 {@code marked-nesting-*} 外层元素参与排版；回调时原始
     * cell 会被该外层元素对应的新 cell 替换。普通零件通常还能凭原 sourceId 查询数据库中的 isRedo
     * 兜底，而拼接路径若不复制此字段，就会在这次替换中只丢失拼接零件的“重做”快照。</p>
     */
    static TypesettingSourceCell createUsedSourceCell(TypesettingProductionPieceVO matchedCell) {
        TypesettingSourceCell newCell = new TypesettingSourceCell();
        newCell.setSourceType(matchedCell.getSourceType());
        newCell.setSourceId(matchedCell.getSourceId());
        newCell.setOrderItemId(matchedCell.getOrderItemId());
        newCell.setQuantity(0);
        newCell.setIsRedo(matchedCell.getIsRedo());
        return newCell;
    }

    private Set<String> resolveMarkedSourceCellKeys(Set<String> nestedElementIds, List<TypesettingProductionPieceVO> sourceCells) {
        if (nestedElementIds == null || nestedElementIds.isEmpty() || sourceCells == null || sourceCells.isEmpty()) {
            return Collections.emptySet();
        }
        Set<String> markedSourceCellKeys = new HashSet<>();
        for (String nestedElementId : nestedElementIds) {
            if (!isMarkedNestingElementId(nestedElementId)) {
                continue;
            }
            TypesettingProductionPieceVO matchedCell = findMatchedSourceCell(nestedElementId, sourceCells);
            if (matchedCell != null) {
                markedSourceCellKeys.add(buildSourceCellKey(matchedCell));
            }
        }
        return markedSourceCellKeys;
    }

    private TypesettingProductionPieceVO findMatchedSourceCell(String nestedElementId, List<TypesettingProductionPieceVO> sourceCells) {
        if (StringUtils.isBlank(nestedElementId) || sourceCells == null || sourceCells.isEmpty()) {
            return null;
        }
        for (TypesettingProductionPieceVO cell : sourceCells) {
            if (matchesSourceCellId(nestedElementId, cell)) {
                return cell;
            }
        }
        return null;
    }

    private String buildSourceCellKey(TypesettingProductionPieceVO cell) {
        if (cell == null) {
            return "";
        }
        return String.join("|",
                StringUtils.isBlank(cell.getSourceType()) ? "" : cell.getSourceType(),
                StringUtils.isBlank(cell.getSourceId()) ? "" : cell.getSourceId(),
                StringUtils.isBlank(cell.getOrderItemId()) ? "" : cell.getOrderItemId());
    }

    private boolean isMarkedNestingElementId(String nestedElementId) {
        return StringUtils.isNotBlank(nestedElementId) && nestedElementId.startsWith(MARKED_NESTING_PREFIX);
    }

    /**
     * 判断 nestedSvg 中解析到的元素 ID 是否对应本次缓存的来源 cell。
     *
     * <p>带 marks 的生产工件提交给算法时，外层元素 ID 会被改写为
     * {@code marked-nesting-{productionPieceId}}，避免和预处理 SVG 内部原始 ID 重复。
     * callback 解析 nestedSvg 回填 cells 时需要把该特殊 ID 还原成原来源 cell，否则生成的印版会丢失
     * typesettingCells。</p>
     */
    private boolean matchesSourceCellId(String nestedElementId, TypesettingProductionPieceVO cell) {
        if (StringUtils.isBlank(nestedElementId) || cell == null) {
            return false;
        }
        if (Objects.equals(nestedElementId, cell.getId())
                || Objects.equals(nestedElementId, cell.getSourceId())) {
            return true;
        }
        if (isMarkedNestingElementId(nestedElementId)) {
            String originalId = nestedElementId.substring(MARKED_NESTING_PREFIX.length());
            return Objects.equals(originalId, cell.getId())
                    || Objects.equals(originalId, cell.getSourceId());
        }
        return false;
    }

    private <T> T scanNestedSvg(String nestedSvg, SvgResourceReader.XmlScanner<T> scanner) throws IOException {
        String value = nestedSvg.trim();
        boolean remoteUrl = value.startsWith("http://") || value.startsWith("https://");
        String completeUrl = buildCompleteOssUrl(value);
        if (completeUrl.startsWith("http://") || completeUrl.startsWith("https://")) {
            try {
                return SvgResourceReader.scanXml(URI.create(completeUrl), scanner);
            } catch (RuntimeException e) {
                if (remoteUrl || !Files.isRegularFile(Path.of(value))) {
                    throw e;
                }
            }
        }
        try (InputStream input = Files.newInputStream(Path.of(value))) {
            return SvgResourceReader.scanXml(input, scanner);
        }
    }

    private String buildCompleteOssUrl(String url) {
        if (StringUtils.isBlank(url)) {
            return url;
        }
        String trimmed = url.trim();
        if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
            return trimmed;
        }
        String normalizedPath = trimmed.startsWith("/") ? trimmed.substring(1) : trimmed;
        if (StringUtils.isBlank(ossBucket) || StringUtils.isBlank(ossEndpoint)) {
            return normalizedPath;
        }
        return "https://" + ossBucket + "." + ossEndpoint + "/" + normalizedPath;
    }

    private String appendManufacturerMetaIdToUploadPath(String uploadPath, TypesettingInfo typesettingInfo) {
        if (StringUtils.isBlank(uploadPath) || typesettingInfo == null) {
            return uploadPath;
        }
        String manufacturerMetaId = typesettingInfo.getManufacturerMetaId();
        if (StringUtils.isBlank(manufacturerMetaId)) {
            return uploadPath;
        }
        String normalizedPath = uploadPath.trim();
        if (normalizedPath.startsWith("/")) {
            normalizedPath = normalizedPath.substring(1);
        }
        if (!normalizedPath.endsWith("/")) {
            normalizedPath = normalizedPath + "/";
        }
        if (normalizedPath.startsWith("printingplate/")) {
            String typesettingId = typesettingInfo.getTypesettingId();
            if (StringUtils.isBlank(typesettingId)) {
                return normalizedPath + manufacturerMetaId + "/";
            }
            return normalizedPath + manufacturerMetaId + "/" + typesettingId + "/";
        }

        if (!normalizedPath.startsWith("forme/")) {
            return normalizedPath + manufacturerMetaId + "/";
        }

        String suffix = normalizedPath.substring("forme/".length());
        return "forme/" + manufacturerMetaId + "/" + suffix;
    }

    private String resolveFormeBusinessId(TypesettingInfo typesettingInfo, TypesettingLayoutMode layoutMode) {
        if (typesettingInfo == null) {
            return null;
        }
        if (isPrintingPlateLayoutMode(layoutMode)) {
            return typesettingInfo.getId();
        }
        return StringUtils.isNotBlank(typesettingInfo.getTypesettingId()) ? typesettingInfo.getTypesettingId() : typesettingInfo.getId();
    }

    private boolean isPrintingPlateLayoutMode(TypesettingLayoutMode layoutMode) {
        layoutMode = resolveLayoutRuleMode(layoutMode);
        return layoutMode == TypesettingLayoutMode.LARGE_VISION_LAYOUT
                || layoutMode == TypesettingLayoutMode.SHAPED_CUTTING_PLT_QR_CIRCLE
                || layoutMode == TypesettingLayoutMode.SHAPED_CUTTING_PLT_QR_CROSS
                || layoutMode == TypesettingLayoutMode.SHAPED_CUTTING_PLT_QR_CIRCLE_5MM
                || layoutMode == TypesettingLayoutMode.SHAPED_CUTTING_PLT_QR_CROSS_5MM
                || layoutMode == TypesettingLayoutMode.RECT_TYPESETTING_PLT_QR_CIRCLE
                || layoutMode == TypesettingLayoutMode.RECT_TYPESETTING_PLT_QR_CROSS
                || layoutMode == TypesettingLayoutMode.GRID_TYPESETTING_PLT_QR_CIRCLE
                || layoutMode == TypesettingLayoutMode.GRID_TYPESETTING_PLT_QR_CROSS;
    }

    private TypesettingLayoutMode resolveLayoutRuleMode(TypesettingLayoutMode layoutMode) {
        return layoutMode == TypesettingLayoutMode.NORMALIZED_SHAPED_TYPESETTING
                ? TypesettingLayoutMode.SHAPED_CUTTING_PLT_QR_CIRCLE : layoutMode;
    }


    private String buildLayoutUploadPath(String manufacturerMetaId, String typesettingInfoId) {
        if (StringUtils.isBlank(typesettingInfoId)) {
            return "layout/";
        }
        if (StringUtils.isBlank(manufacturerMetaId)) {
            return "layout/" + typesettingInfoId + "/";
        }
        return "layout/" + manufacturerMetaId + "/" + typesettingInfoId + "/";
    }

    private void applyFormeGenerationResult(TypesettingInfo typesettingInfo, FormeGenerationResponse.Result formeResult) {
        if (typesettingInfo == null || formeResult == null) {
            return;
        }
        TypesettingElement element = typesettingInfo.getElement();
        if (element == null) {
            element = new TypesettingElement();
            typesettingInfo.setElement(element);
        }

        element.setJson(buildCompleteOssUrl(formeResult.getJson()));
        element.setFormeSvg(buildCompleteOssUrl(formeResult.getFormeSvg()));
        element.setPlt(convertPltObjectName(formeResult.getPlt()));
    }

    /**
     * 更新排版记录前合并库内已存在的 marks，避免“先清空再写入”导致历史 marks 丢失。
     * 说明：仅用于落库数据合并；不会改写 formeRequest 的 marks 拼接来源。
     */
    private void mergeExistingMarksBeforeUpdate(TypesettingInfo target) {
        if (isSublimationTypesetting(target) && isMirrorTypesettingInfo(target)) {
            target.setMarks(new LinkedHashMap<>());
            return;
        }
        if (target == null || StringUtils.isBlank(target.getId())) {
            return;
        }
        TypesettingInfo persisted = domainTypesettingService.findById(target.getId());
        if (persisted == null || persisted.getMarks() == null || persisted.getMarks().isEmpty()) {
            return;
        }
        LinkedHashMap<String, String> mergedMarks = new LinkedHashMap<>(persisted.getMarks());
        if (target.getMarks() != null && !target.getMarks().isEmpty()) {
            mergedMarks.putAll(target.getMarks());
        }
        target.setMarks(mergedMarks);
    }

    private TypesettingElement.PltObjectName convertPltObjectName(FormeGenerationResponse.PltObjectName plt) {
        if (plt == null) {
            return null;
        }
        return new TypesettingElement.PltObjectName(
                buildCompleteOssUrl(plt.getNormal()),
                buildCompleteOssUrl(plt.getReverse())
        );
    }

    /**
     * 仅生成二维码图片（Base64），不上传 OSS
     */
    public GenerateQrCodeResult generateQrCode(GenerateQrCodeRequest request) {
        if (request == null || StringUtils.isBlank(request.getContent())) {
            throw new IllegalArgumentException("二维码内容不能为空");
        }
        if (StringUtils.isBlank(request.getManufacturerMetaId())) {
            throw new IllegalArgumentException("manufacturerMetaId 不能为空");
        }

        try {
            QRCodeWriter writer = new QRCodeWriter();
            BitMatrix bitMatrix = writer.encode(request.getContent(), BarcodeFormat.QR_CODE, 512, 512);
            ByteArrayOutputStream outputStream = new ByteArrayOutputStream();
            MatrixToImageWriter.writeToStream(bitMatrix, "PNG", outputStream);
            byte[] bytes = outputStream.toByteArray();
            String base64 = Base64.getEncoder().encodeToString(bytes);

            GenerateQrCodeResult result = new GenerateQrCodeResult();
            result.setManufacturerMetaId(request.getManufacturerMetaId());
            result.setContent(request.getContent());
            result.setQrCodeBase64(base64);
            return result;
        } catch (Exception e) {
            throw new RuntimeException("生成二维码失败: " + e.getMessage(), e);
        }
    }

    /**
     * 生成临时码:
     * 1) 每个 manufacturerMetaId 维护 1~100000 的循环序列
     * 2) 每次取队首数字，使用后放到队尾
     * 3) 临时码格式: xxx（即号码池中的数字字符串）
     */
    public GenerateTempCodeResult generateTempCode(GenerateTempCodeRequest request) {
        if (request == null || StringUtils.isBlank(request.getManufacturerMetaId())) {
            throw new IllegalArgumentException("manufacturerMetaId 不能为空");
        }
        String manufacturerMetaId = request.getManufacturerMetaId();
        String queueKey = TEMP_CODE_QUEUE_KEY_PREFIX + manufacturerMetaId;
        initTempCodeQueueIfAbsent(manufacturerMetaId, queueKey);

        Long codeNumber = rotateAndGetCodeNumber(queueKey);
        if (codeNumber == null) {
            initTempCodeQueueIfAbsent(manufacturerMetaId, queueKey);
            codeNumber = rotateAndGetCodeNumber(queueKey);
        }
        if (codeNumber == null) {
            throw new RuntimeException("临时码号码池为空，无法生成");
        }

        GenerateTempCodeResult result = new GenerateTempCodeResult();
        result.setManufacturerMetaId(manufacturerMetaId);
        result.setCodeNumber(codeNumber);
        result.setTempCode(String.valueOf(codeNumber));
        return result;
    }

    private void initTempCodeQueueIfAbsent(String manufacturerMetaId, String queueKey) {
        String initFlagKey = TEMP_CODE_QUEUE_INIT_KEY_PREFIX + manufacturerMetaId;
        Boolean firstInit = redisTemplate.opsForValue().setIfAbsent(initFlagKey, "1");
        if (Boolean.TRUE.equals(firstInit) || redisTemplate.opsForList().size(queueKey) == 0) {
            List<Object> initialNumbers = new ArrayList<>(TEMP_CODE_QUEUE_MAX);
            for (long i = 1; i <= TEMP_CODE_QUEUE_MAX; i++) {
                initialNumbers.add(i);
            }
            redisTemplate.delete(queueKey);
            redisTemplate.opsForList().rightPushAll(queueKey, initialNumbers);
        }
    }

    private Long rotateAndGetCodeNumber(String queueKey) {
        DefaultRedisScript<String> script = new DefaultRedisScript<>();
        script.setResultType(String.class);
        script.setScriptText(
                "local v = redis.call('LPOP', KEYS[1]); " +
                        "if (not v) then return nil end; " +
                        "redis.call('RPUSH', KEYS[1], v); " +
                        "return v;"
        );
        String code = redisTemplate.execute(script, Collections.singletonList(queueKey));
        if (StringUtils.isBlank(code)) {
            return null;
        }
        return Long.parseLong(code);
    }

}

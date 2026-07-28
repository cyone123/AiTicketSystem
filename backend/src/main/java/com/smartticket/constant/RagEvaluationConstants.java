package com.smartticket.constant;

public final class RagEvaluationConstants {

    private RagEvaluationConstants() {
    }

    public static final String DATASET_ACTIVE = "ACTIVE";
    public static final String DATASET_ARCHIVED = "ARCHIVED";

    public static final String CASE_READY = "READY";
    public static final String CASE_REVIEW_NEEDED = "REVIEW_NEEDED";
    public static final String CASE_DRAFT = "DRAFT";

    public static final String RUN_PENDING = "PENDING";
    public static final String RUN_RUNNING = "RUNNING";
    public static final String RUN_COMPLETED = "COMPLETED";
    public static final String RUN_FAILED = "FAILED";

    public static final String ROUTE_LOCAL_KB = "LOCAL_KB";
    public static final String ROUTE_WEB_SEARCH = "WEB_SEARCH";
    public static final String ROUTE_TICKET_ESCALATION = "TICKET_ESCALATION";
    public static final String ROUTE_REFUSE = "REFUSE";
    public static final String ROUTE_NO_ANSWER = "NO_ANSWER";
    /** 仅用于实际运行结果，不能作为评估样例的期望路由。 */
    public static final String ROUTE_ROUTER_ERROR = "ROUTER_ERROR";

    public static final String TRACE_ONLINE = "ONLINE";
    public static final String TRACE_EVALUATION = "EVALUATION";
}

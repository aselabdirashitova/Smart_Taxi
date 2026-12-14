package kg.smarttaxi.common.admin;

/** Shared route names for the ADMIN API namespace. */
public final class AdminApiPaths {
    public static final String ROOT = "/api/admin";
    public static final String DASHBOARD = ROOT + "/dashboard";
    public static final String DRIVERS = ROOT + "/drivers";
    public static final String DISPATCHER = ROOT + "/dispatcher";
    public static final String PASSENGERS = ROOT + "/passengers";
    public static final String ORDERS = ROOT + "/orders";
    public static final String TARIFFS = ROOT + "/tariffs";
    public static final String ANALYTICS = ROOT + "/analytics";
    public static final String COMPLAINTS = ROOT + "/complaints";
    public static final String SETTINGS = ROOT + "/settings";
    public static final String TRAFFIC = ROOT + "/traffic";

    private AdminApiPaths() { }
}

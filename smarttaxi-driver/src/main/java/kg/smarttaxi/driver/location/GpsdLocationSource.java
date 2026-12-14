package kg.smarttaxi.driver.location;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import kg.smarttaxi.common.driver.DriverLocationRequest;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.function.Consumer;

/** Optional real GPS receiver via gpsd's JSON TPV protocol. No fabricated fixes. */
public final class GpsdLocationSource implements AutoCloseable {
    private volatile boolean closed;
    private volatile Socket socket;
    private Thread worker;

    public void start(Consumer<DriverLocationRequest> onFix,Consumer<String> onStatus) {
        worker=new Thread(() -> {
            ObjectMapper json=new ObjectMapper();
            while(!closed) {
                try(Socket connection=new Socket()) {
                    socket=connection;
                    connection.connect(new InetSocketAddress(System.getProperty("smarttaxi.gpsd.host","localhost"),
                            Integer.getInteger("smarttaxi.gpsd.port",2947)),5000);
                    connection.setSoTimeout(15000);
                    connection.getOutputStream().write("?WATCH={\"enable\":true,\"json\":true};\n".getBytes(StandardCharsets.UTF_8));
                    BufferedReader reader=new BufferedReader(new InputStreamReader(connection.getInputStream(),StandardCharsets.UTF_8));
                    String line;
                    while(!closed && (line=reader.readLine())!=null) {
                        JsonNode data=json.readTree(line);
                        if("TPV".equals(data.path("class").asText())) {
                            DriverLocationRequest fix=parseFix(data,java.time.Instant.now());
                            if(fix==null) { onStatus.accept("GPS: ожидается свежая спутниковая фиксация"); continue; }
                            onFix.accept(fix);
                        }
                    }
                } catch(Exception e) {
                    if(!closed) onStatus.accept("GPS недоступен. Проверяются подключение и приёмник");
                } finally { socket=null; }
                try { Thread.sleep(5000); } catch(InterruptedException e) { return; }
            }
        },"driver-gpsd");
        worker.setDaemon(true); worker.start();
    }
    static DriverLocationRequest parseFix(JsonNode data,java.time.Instant now) {
        if(!"TPV".equals(data.path("class").asText()) || data.path("mode").asInt()<2
                || !data.path("lat").isNumber() || !data.path("lon").isNumber()) return null;
        if(data.hasNonNull("time")) {
            java.time.Instant time=java.time.Instant.parse(data.get("time").asText());
            if(java.time.Duration.between(time,now).abs().toSeconds()>30) return null;
        }
        DriverLocationRequest fix=new DriverLocationRequest(data.get("lat").asDouble(),data.get("lon").asDouble(),"GPS");
        fix.validate(); return fix;
    }
    @Override public void close() {
        closed=true;
        Socket current=socket;
        if(current!=null) try { current.close(); } catch(IOException ignored) { }
        if(worker!=null) worker.interrupt();
    }
}

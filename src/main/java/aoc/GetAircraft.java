package aoc;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.PropertyNamingStrategies;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Collectors;

public class GetAircraft {

    record AircraftEntry(String hex,
                         String callsign,
                         String ts,
                         String lat,
                         String lon,
                         String altFt,
                         String gsKt,
                         String trackDeg,
                         String vrateFpm,
                         String squawk,
                         String aircraftTypeIcao,
                         String originAirportIcao,
                         String destinationAirportIcao) {

        long tsToLong() {
            return Long.parseLong(ts.substring(0, 10));
        }

        FlightKey key() {
            return new FlightKey(
                    orEmpty(hex),
                    orEmpty(callsign),
                    orEmpty(aircraftTypeIcao),
                    orEmpty(originAirportIcao),
                    orEmpty(destinationAirportIcao));
        }

        private static String orEmpty(String s) {
            return s == null ? "" : s;
        }
    }

    record FlightKey(String hex,
                     String callsign,
                     String aircraftTypeIcao,
                     String originAirportIcao,
                     String destinationAirportIcao) {

        @Override
        public String toString() {
            return hex + " / " + (callsign.isEmpty() ? "(no callsign)" : callsign)
                    + " / " + (aircraftTypeIcao.isEmpty() ? "?" : aircraftTypeIcao)
                    + " / " + (originAirportIcao.isEmpty() ? "?" : originAirportIcao)
                    + " → " + (destinationAirportIcao.isEmpty() ? "?" : destinationAirportIcao);
        }
    }

    private static final ObjectMapper MAPPER = JsonMapper.builder()
            .propertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE)
            .build();

    static void main(String[] args) throws IOException {
        if (args.length != 1) {
            System.out.println("Run: ./gradlew GetAircraft --args=\"<token>\"");
            System.exit(2);
        }

        var aircraftEntries = readAircraftEntries(args[0]);

        List<AircraftEntry> target = aircraftEntries.stream()
                .filter(a -> "a959fa".equals(a.hex()))
                .filter(a -> "7700".equals(a.squawk()))
                .filter(a -> a.lat() != null && a.lon() != null && a.altFt() != null)
                .sorted(Comparator.comparingLong(AircraftEntry::tsToLong))
                .toList();

        var clean = removeSpeedOutliers(target, 400);
        System.out.printf("Target: %d reports, %d after outlier removal%n", target.size(), clean.size());

        var segments = splitByAltitudeJumps(clean);
        System.out.println("Segments: " + segments.size());

        createAndStoreHtml(segments);
    }

    private static void createAndStoreHtml(List<Segment> segments) throws IOException {
        var html = new StringBuilder("<html><body style='display:flex;flex-wrap:wrap;gap:8px;font-family:sans-serif'>");
        for (int i = 0; i < segments.size(); i++) {
            var seg = segments.get(i);
            var svg = toSvg(seg.points(), seg.high());
            var name = "seg-%02d-%s.svg".formatted(i, seg.high() ? "high" : "low");
            Files.writeString(Path.of(name), svg);
            html.append("<figure style='margin:0'>")
                    .append(svg)
                    .append("<figcaption>")
                    .append(name)
                    .append(" n=")
                    .append(seg.points().size())
                    .append("</figcaption></figure>");
            System.out.printf("%s  n=%d%n", name, seg.points().size());
        }
        Files.writeString(Path.of("segments.html"), html.append("</body></html>").toString());
    }

    static List<AircraftEntry> readAircraftEntries(String token) {
        try (var client = HttpClient.newHttpClient()) {
            var request = HttpRequest.newBuilder()
                    .uri(URI.create("https://squawk-challenge.airspace-intelligence.com/traffic?token=" + token))
                    .GET()
                    .build();

            var response = client.send(request, HttpResponse.BodyHandlers.ofString());
            System.out.println("Status: " + response.statusCode());

            List<AircraftEntry> aircraftEntries = MAPPER.readValue(response.body(), new TypeReference<>() {
            });

            var groups = aircraftEntries.stream()
                    .collect(Collectors.groupingBy(
                            AircraftEntry::key,
                            Collectors.collectingAndThen(
                                    Collectors.toList(),
                                    list -> list.stream()
                                            .sorted(Comparator.comparingLong(AircraftEntry::tsToLong))
                                            .toList())));

            System.out.println("Total records : " + aircraftEntries.size());
            System.out.println("Filtered      : " + groups.values().stream().mapToLong(List::size).sum());
            System.out.println("Unique groups : " + groups.size());
            System.out.println();

            return aircraftEntries;
        } catch (IOException | RuntimeException | InterruptedException e ) {
            IO.println("Exception when reading from the endpoint: " + e.getLocalizedMessage());
            return List.of();
        }
    }

    record Segment(boolean high, List<AircraftEntry> points) {
    }

    /** New segment whenever altitude changes by more than {@code jump} ft between consecutive reports. */
    static List<Segment> splitByAltitudeJumps(List<AircraftEntry> sorted) {
        var result = new ArrayList<Segment>();
        var current = new ArrayList<AircraftEntry>();
        boolean high = false;
        AircraftEntry prev = null;
        for (var ae : sorted) {
            if (prev != null) {
                double d = Double.parseDouble(ae.altFt()) - Double.parseDouble(prev.altFt());
                if (Math.abs(d) > (double) 800) {
                    if (!current.isEmpty()) {
                        result.add(new Segment(high, List.copyOf(current)));
                    }
                    current.clear();
                    high = d > 0;
                }
            }
            current.add(ae);
            prev = ae;
        }
        if (!current.isEmpty()) {
            result.add(new Segment(high, List.copyOf(current)));
        }
        return result;
    }

    /** Drops reports whose implied speed from the last accepted report exceeds maxKt (real traffic is ~210 kt). */
    static List<AircraftEntry> removeSpeedOutliers(List<AircraftEntry> sorted, double maxKt) {
        var out = new ArrayList<AircraftEntry>();
        AircraftEntry last = null;
        for (var a : sorted) {
            if (last != null) {
                double lat1 = Double.parseDouble(last.lat()), lon1 = Double.parseDouble(last.lon());
                double lat2 = Double.parseDouble(a.lat()), lon2 = Double.parseDouble(a.lon());
                double dyNm = (lat2 - lat1) * 60;
                double dxNm = (lon2 - lon1) * 60 * Math.cos(Math.toRadians((lat1 + lat2) / 2));
                double nm = Math.hypot(dxNm, dyNm);
                double dtH = Math.max(1, a.tsToLong() - last.tsToLong()) / 3600.0;
                if (nm / dtH > maxKt) {
                    continue;
                }
            }
            out.add(a);
            last = a;
        }
        return out;
    }

    /** The message is flown rotated by about 20.3 degrees; this undoes it. */
    static final double TILT_DEG = 20.3;

    static String toSvg(List<AircraftEntry> pts, boolean high) {
        final int size = 300, pad = 15;
        double lat0 = pts.stream().mapToDouble(a -> Double.parseDouble(a.lat())).average().orElse(0);
        double kx = Math.cos(Math.toRadians(lat0));          // shrink longitude degrees
        double c = Math.cos(Math.toRadians(TILT_DEG)), sn = Math.sin(Math.toRadians(TILT_DEG));

        double[] xs = new double[pts.size()], ys = new double[pts.size()];
        for (int i = 0; i < pts.size(); i++) {
            double x = Double.parseDouble(pts.get(i).lon()) * kx;
            double y = Double.parseDouble(pts.get(i).lat());
            xs[i] = x * c + y * sn;                          // rotate (north-up coordinates)
            ys[i] = -x * sn + y * c;
        }
        double x0 = Arrays.stream(xs).min().orElse(0), x1 = Arrays.stream(xs).max().orElse(1);
        double y0 = Arrays.stream(ys).min().orElse(0), y1 = Arrays.stream(ys).max().orElse(1);
        double s = (size - 2.0 * pad) / Math.max(Math.max(x1 - x0, y1 - y0), 1e-9);

        var points = new StringBuilder();
        double sx = 0, sy = 0, ex = 0, ey = 0;
        for (int i = 0; i < xs.length; i++) {
            double px = pad + (xs[i] - x0) * s, py = size - pad - (ys[i] - y0) * s;
            points.append("%.1f,%.1f ".formatted(px, py));
            if (i == 0) { sx = px; sy = py; }
            ex = px; ey = py;
        }
        var stroke = high ? "#aaa" : "black";                // high = repositioning hops, drawn faded
        return "<svg xmlns='http://www.w3.org/2000/svg' width='%d' height='%d'>".formatted(size, size)
                + "<rect width='100%' height='100%' fill='white' stroke='#ccc'/>"
                + "<polyline fill='none' stroke='" + stroke + "' stroke-width='3' stroke-linejoin='round' points='" + points + "'/>"
                + "<circle cx='%.1f' cy='%.1f' r='5' fill='green'/>".formatted(sx, sy)
                + "<circle cx='%.1f' cy='%.1f' r='5' fill='red'/>".formatted(ex, ey)
                + "</svg>";
    }
}
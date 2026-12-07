package aoc;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

public class GetToken {

    void main(String[] args) throws IOException, InterruptedException {
        if (args.length != 1) {
            IO.println("Run: ./gradlew runGetToken --args=\"<email_address>\"");
            System.exit(1);
        }

        try (var client = HttpClient.newHttpClient()) {
            var request = HttpRequest.newBuilder()
                    .uri(URI.create("https://squawk-challenge.airspace-intelligence.com/squawk?email=" + args[0]))
                    .header("Accept", "JSON")
                    .GET()
                    .build();

            var response = client.send(request, HttpResponse.BodyHandlers.ofString());
            readResponse(response);
        }
    }

    static void readResponse(HttpResponse<String> response) {
        var status = response.statusCode();
        var body = response.body();

        IO.println("URL: " + response.uri());
        IO.println("Status: " + status);
        IO.println("Content-type: " + response.headers().firstValue("Content-Type").orElse("n/a"));
        IO.println("Headers:");
        response.headers().map().forEach((k, v) -> IO.println("  " + k + ": " + String.join(", ", v)));

        IO.println();
        IO.println("------");
        IO.println(body);
        IO.println("-------");
    }
}

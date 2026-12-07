package aoc;

import java.io.IOException;
import java.net.http.HttpClient;
import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

public class Check {

    void main(String [] args) throws IOException, InterruptedException {
        if (args.length != 2) {
            IO.println("usage: java Check.java <token> <guess>");
            System.exit(2);
        }

        // Token and guess in the JSON body
        var json = """
                {
                  "token": "%s",
                  "guess": "%s"
                }
                """.formatted(args[0], args[1]);

        HttpResponse<String> response;
        try (var client = HttpClient.newBuilder().build()) {
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create("https://squawk-challenge.airspace-intelligence.com/check"))
                    .timeout(Duration.ofSeconds(15))
                    .header("Content-Type", "application/json")
                    .header("Accept", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(json))
                    .build();

            response = client.send(request, HttpResponse.BodyHandlers.ofString());
        }

        System.out.println("Status: " + response.statusCode());
        response.headers().map().forEach((k, v) -> System.out.println(k + ": " + String.join(", ", v)));
        System.out.println("\nBody:\n" + response.body());
    }
}

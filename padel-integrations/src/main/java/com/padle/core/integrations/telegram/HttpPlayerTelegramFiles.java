package com.padle.core.integrations.telegram;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.padle.core.application.telegram.PlayerTelegramFileDownload;
import com.padle.core.integrations.telegram.TelegramBotJson.ApiResponse;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpMethod;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;

public class HttpPlayerTelegramFiles implements PlayerTelegramFileDownload {
    private final String botToken;
    private final RestTemplate http;

    public HttpPlayerTelegramFiles(String botToken, RestTemplate http) {
        this.botToken = botToken;
        this.http = http;
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record TelegramFile(@JsonProperty("file_path") String path, @JsonProperty("file_size") Long size) {}
    record Request(@JsonProperty("file_id") String id) {}

    @Override
    public byte[] download(String fileId, int maxBytes) {
        try {
            var response = http.exchange("https://api.telegram.org/bot" + botToken + "/getFile",
                    HttpMethod.POST, new HttpEntity<>(new Request(fileId)),
                    new ParameterizedTypeReference<ApiResponse<TelegramFile>>() {}).getBody();
            if (response == null || !response.ok() || response.result() == null) {
                throw new Unavailable();
            }
            var file = response.result();
            if (file.path() == null || !file.path().matches("[A-Za-z0-9_/-]+\\.[A-Za-z0-9]+")
                    || file.path().contains("..") || file.path().startsWith("/")
                    || (file.size() != null && file.size() > maxBytes)) {
                throw new InvalidFile();
            }
            return read(file.path(), maxBytes);
        } catch (RestClientException error) {
            throw new Unavailable();
        }
    }

    private byte[] read(String path, int maxBytes) {
        var bytes = http.execute("https://api.telegram.org/file/bot" + botToken + "/" + path,
                HttpMethod.GET, null, response -> {
                    if (response.getHeaders().getContentLength() > maxBytes) {
                        throw new InvalidFile();
                    }
                    return response.getBody().readNBytes(maxBytes + 1);
                });
        if (bytes == null || bytes.length > maxBytes) {
            throw new InvalidFile();
        }
        return bytes;
    }
}

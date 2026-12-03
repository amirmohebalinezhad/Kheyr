using System.Text.Json;
using Kheyr.Domain.Options;
using Microsoft.Extensions.Logging;
using Microsoft.Extensions.Options;

namespace Kheyr.Infrastructure.Services;

/// <summary>
/// Sends one SMS through Kavenegar's REST API
/// (<c>POST {base}/v1/{apikey}/sms/send.json</c>, form body <c>receptor</c>,
/// <c>sender</c>, <c>message</c>). Kavenegar answers with
/// <c>{ return: { status, message }, entries: [...] }</c>; only
/// <c>return.status == 200</c> means the message was accepted.
/// The API key is optional in configuration so a missing key is a logged,
/// non-fatal delivery failure rather than a startup crash.
/// </summary>
public class KavenegarSmsSender(
    HttpClient http,
    IOptions<KavenegarOptions> options,
    ILogger<KavenegarSmsSender> logger)
{
    private readonly KavenegarOptions _options = options.Value;

    public async Task<bool> SendAsync(string receptorE164, string message, CancellationToken ct)
    {
        var apiKey = _options.ApiKey;
        if (string.IsNullOrWhiteSpace(apiKey))
        {
            logger.LogError("Kavenegar ApiKey is not configured; cannot deliver the OTP");
            return false;
        }

        // Kavenegar expects the local format without the leading plus.
        var receptor = receptorE164.StartsWith('+') ? receptorE164[1..] : receptorE164;
        var url = $"{_options.BaseUrl.TrimEnd('/')}/v1/{apiKey}/sms/send.json";
        var fields = new Dictionary<string, string>
        {
            ["receptor"] = receptor,
            ["message"] = message,
        };
        if (!string.IsNullOrWhiteSpace(_options.Sender))
            fields["sender"] = _options.Sender;
        using var form = new FormUrlEncodedContent(fields);

        try
        {
            using var response = await http.PostAsync(url, form, ct);
            var body = await response.Content.ReadAsStringAsync(ct);
            if (!response.IsSuccessStatusCode)
            {
                logger.LogError("Kavenegar responded {Status}: {Body}", (int)response.StatusCode, Truncate(body));
                return false;
            }

            using var json = JsonDocument.Parse(body);
            var status = json.RootElement
                .GetProperty("return")
                .GetProperty("status")
                .GetInt32();
            if (status == 200) return true;

            var returnMessage = json.RootElement.GetProperty("return").TryGetProperty("message", out var m)
                ? m.GetString()
                : null;
            logger.LogError("Kavenegar rejected the message: status {Status} {Message}", status, returnMessage);
            return false;
        }
        catch (Exception ex) when (ex is HttpRequestException or TaskCanceledException or JsonException)
        {
            logger.LogError(ex, "Kavenegar request failed");
            return false;
        }
    }

    private static string Truncate(string value) => value.Length <= 500 ? value : value[..500];
}

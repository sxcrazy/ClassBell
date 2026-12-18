import Foundation

enum Source {
    static func link(_ text: String) throws -> URL {
        let message = Problem("请从学习通「我的课表」右上角点「下载」，复制完整的个人课表链接。也可以导入原始 .xls。")
        let raw = text.trimmed.replacingOccurrences(of:"&amp;",with:"&").replacingOccurrences(of:"\\&",with:"&")
        guard raw.utf8.count <= 16384, !raw.contains(where: \.isWhitespace),
              let parts = URLComponents(string:raw,encodingInvalidCharacters:false),
              parts.scheme?.lowercased()=="https", let host = parts.host?.lowercased(),
              parts.user == nil, parts.password == nil, parts.port == nil, parts.fragment == nil,
              !parts.percentEncodedPath.contains("%"), !parts.path.contains(".."),
              let url = parts.url else { throw message }
        let academic = host.hasSuffix(".edu.cn") || host.hasSuffix(".chaoxing.com") || host == "chaoxing.com"
        if parts.path == "/report/reportJsp/showReport.jsp" {
            let query = parts.queryItems ?? []
            let reports = query.filter { $0.name.lowercased()=="rpx" }
            let types = query.filter { $0.name.lowercased()=="v_type" }
            guard academic || host.hasSuffix(".cn"), reports.count==1, types.count==1,
                  types[0].value=="xskb", let report=reports[0].value,
                  report.range(of:#"(?i)^(?:[a-z0-9_-]+/){0,12}xskb\.rpx$"#,options:.regularExpression) != nil else { throw message }
        } else {
            let names = ["timetable","course","schedule","kebiao","xskb","kbprint","kbcx","class-table"]
            guard academic, names.contains(where:{ parts.path.lowercased().contains($0) }) else { throw message }
        }
        return url
    }
    static func parse(_ data: Data) throws -> Report {
        if data.starts(with: Workbook.magic) { return try Report(Workbook.read(data)) }
        return try Report(WebTable.decode(data))
    }
}

final class SchoolDownload: NSObject, URLSessionTaskDelegate {
    func urlSession(_ session: URLSession, task: URLSessionTask, willPerformHTTPRedirection response: HTTPURLResponse,
                    newRequest request: URLRequest, completionHandler: @escaping (URLRequest?) -> Void) {
        completionHandler(nil)
    }
    static func fetch(_ url: URL) async throws -> Report {
        let config = URLSessionConfiguration.ephemeral
        config.urlCache = nil
        config.httpCookieStorage = nil
        config.urlCredentialStorage = nil
        config.timeoutIntervalForResource = 25
        let session = URLSession(configuration:config,delegate:SchoolDownload(),delegateQueue:nil)
        defer { session.invalidateAndCancel() }
        let (stream,response) = try await session.bytes(from:url)
        guard (response as? HTTPURLResponse)?.statusCode==200 else { throw Problem("课表需要登录或链接失效，请重新复制或导入原始 .xls。") }
        var data = Data()
        for try await byte in stream {
            guard data.count < 4194304 else { throw Problem("课表超过 4 MB。") }
            data.append(byte)
        }
        return try Source.parse(data)
    }
    static func local(_ url: URL) async throws -> Report {
        let granted = url.startAccessingSecurityScopedResource()
        defer { if granted { url.stopAccessingSecurityScopedResource() } }
        let handle = try FileHandle(forReadingFrom:url)
        defer { try? handle.close() }
        guard let data = try handle.read(upToCount:4194305), data.count<=4194304 else { throw Problem("请选择 4 MB 以内的课表文件。") }
        return try Source.parse(data)
    }
}

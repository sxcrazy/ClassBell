import Foundation

// Limited CFB / BIFF8 reader for the first visible worksheet. No macro or formula execution.
enum Workbook {
    static let invalid = Problem("无法读取 .xls，请选择原始 Excel 97–2003 课表。")
    static let magic: [UInt8] = [0xd0,0xcf,0x11,0xe0,0xa1,0xb1,0x1a,0xe1]
    struct Bytes {
        let data: [UInt8]
        func int(_ at: Int, _ count: Int = 4) throws -> Int {
            guard at >= 0, at+count <= data.count else { throw invalid }
            var value = 0
            for i in 0..<count { value |= Int(data[at+i]) << (8*i) }
            return value
        }
        func word(_ at: Int) throws -> Int { try int(at,2) }
        func chain(_ fat: [Int], _ start: Int, size: Int, length: Int? = nil, base: Int? = nil) throws -> Bytes {
            var id = start, used = Set<Int>(), bytes = [UInt8]()
            while id != 0xfffffffe {
                let offset = (base ?? size) + id*size
                guard fat.indices.contains(id), offset+size <= data.count, used.insert(id).inserted else { throw invalid }
                bytes += data[offset..<(offset+size)]
                id = fat[id]
            }
            if let length {
                guard length > 0, length <= bytes.count, bytes.count-length < size else { throw invalid }
                bytes.removeLast(bytes.count-length)
            }
            return Bytes(data:bytes)
        }
        func book() throws -> Bytes {
            guard data.starts(with:magic), data.count >= 512, data.count <= 4194304 else { throw invalid }
            let shift = try word(30), count = try int(44)
            guard [9,12].contains(shift), (1...109).contains(count), try int(72)==0,
                  try word(28)==65534, try word(32)==6, try int(56)==4096 else { throw invalid }
            let size = 1 << shift
            var fat = [Int]()
            for i in 0..<count {
                let p = try (int(76+i*4)+1)*size
                for j in stride(from:p, to:p+size, by:4) { fat.append(try int(j)) }
            }
            let dir = try chain(fat,int(48),size:size)
            for p in stride(from:128, to:dir.data.count, by:128) where dir.data[p+66] == 2 {
                let n = try dir.word(p+64)
                guard (2...64).contains(n), n%2 == 0 else { throw invalid }
                let name = String(bytes:dir.data[p..<(p+n-2)], encoding:.utf16LittleEndian)?.lowercased()
                guard name == "workbook" || name == "book" else { continue }
                let start = try dir.int(p+116), len = try dir.int(p+120)
                if len >= 4096 { return try chain(fat,start,size:size,length:len) }
                let table = try chain(fat,int(60),size:size,length:int(64)*size)
                let mini = try stride(from:0,to:table.data.count,by:4).map { try table.int($0) }
                let root = try chain(fat,dir.int(116),size:size,length:dir.int(120))
                return try root.chain(mini,start,size:64,length:len,base:0)
            }
            throw invalid
        }
    }

    struct Strings {
        let bytes: Bytes
        var pos: Int
        var end: Int
        mutating func next() throws {
            guard try bytes.word(end)==0x3c else { throw invalid }
            pos = end+4
            end = try pos+bytes.word(end+2)
            guard end > pos, end <= bytes.data.count else { throw invalid }
        }
        mutating func raw(_ size: Int) throws -> Int {
            var result = 0
            for i in 0..<size {
                if pos==end { try next() }
                result |= Int(bytes.data[pos]) << (8*i)
                pos += 1
            }
            return result
        }
        mutating func string() throws -> String {
            let n = try raw(2), flags = try raw(1)
            let runs = flags & 8 == 0 ? 0 : try raw(2)
            let ext = flags & 4 == 0 ? 0 : try raw(4)
            guard n <= 32767, runs <= n+1, ext <= bytes.data.count else { throw invalid }
            var wide = flags & 1 != 0
            var chars = [UInt16]()
            for _ in 0..<n {
                if pos==end { try next(); wide = try raw(1) & 1 != 0 }
                let width = wide ? 2 : 1
                guard pos+width <= end else { throw invalid }
                chars.append(UInt16(try raw(width)))
            }
            var skip = runs*4 + ext
            while skip > 0 {
                if pos==end { try next() }
                let amount = min(skip,end-pos)
                pos += amount
                skip -= amount
            }
            return String(decoding:chars, as:UTF16.self)
        }
    }

    static func read(_ data: Data) throws -> [Cell] {
        guard data.count <= 4194304 else { throw invalid }
        let b = try Bytes(data:Array(data)).book()
        guard try b.word(0)==0x809, try b.word(4)==0x600, try b.word(6)==5 else { throw invalid }
        var shared = [String](), spans = [Int:(Int,Int)](), cells = [Int:String]()
        var p = 0, sheet: Int?, started = false, budget = 1_000_000
        func number(_ x: Double) throws -> String {
            guard x.isFinite else { throw invalid }
            return String(format:"%.15g",locale:Locale(identifier:"en_US_POSIX"),x)
        }
        func rk(_ pos: Int) throws -> String {
            let bits = try b.int(pos)
            let v = bits & 2 == 0 ? Double(bitPattern:UInt64(bits & 0xfffffffc)<<32) :
                Double(Int32(truncatingIfNeeded:bits)>>2)
            return try number(bits & 1 == 0 ? v : v/100)
        }
        func add(_ key: Int, _ value: String) throws {
            budget -= value.utf8.count
            guard budget >= 0, cells.count < 16384 else { throw invalid }
            cells[key] = value
        }
        while p+4 <= b.data.count {
            let type = try b.word(p), len = try b.word(p+2)
            p += 4
            var end = p+len
            guard end <= b.data.count, type != 0x2f else { throw invalid }
            if type == 0x0a {
                if started {
                    return cells.keys.sorted().map { key in
                        let span = spans[key] ?? (1,1)
                        return Cell(row:key/256,col:key%256,height:span.0,width:span.1,text:cells[key]!)
                    }
                }
                guard let sheet, sheet >= end, try b.word(sheet)==0x809, try b.word(sheet+6)==0x10 else { throw invalid }
                p = sheet
                started = true
                continue
            }
            if !started {
                if type==0x85, len>=8, sheet==nil, try b.word(p+4)==0 { sheet = try b.int(p) }
                if type==0xfc {
                    guard len>=8, shared.isEmpty else { throw invalid }
                    let count = try b.int(p+4)
                    guard count<=16384 else { throw invalid }
                    var reader = Strings(bytes:b,pos:p+8,end:end)
                    for _ in 0..<count { shared.append(try reader.string()) }
                    end = reader.end
                }
            } else if type==0xe5 {
                guard len>=2, try b.word(p)*8+2==len, spans.count+len/8<=16384 else { throw invalid }
                for pos in stride(from:p+2,to:end,by:8) {
                    let r = try b.word(pos), c = try b.word(pos+4)
                    let bottom = try b.word(pos+2), right = try b.word(pos+6)
                    guard bottom>=r, right>=c, right<256 else { throw invalid }
                    spans[r*256+c] = (bottom-r+1,right-c+1)
                }
            } else if [0xfd,0x204,0x203,0x27e,0xbd].contains(type) {
                guard len>=9 else { throw invalid }
                let col = try b.word(p+2), key = try b.word(p)*256 + col
                guard col < 256 else { throw invalid }
                switch type {
                case 0xfd:
                    let i = try b.int(p+6)
                    guard len>=10, shared.indices.contains(i) else { throw invalid }
                    try add(key,shared[i])
                case 0x204:
                    var reader = Strings(bytes:b,pos:p+6,end:end)
                    try add(key,reader.string())
                    end = reader.end
                case 0x203:
                    guard len>=14 else { throw invalid }
                    let bits = try UInt64(b.int(p+6)) | (UInt64(b.int(p+10))<<32)
                    try add(key,number(Double(bitPattern:bits)))
                case 0x27e:
                    guard len>=10 else { throw invalid }
                    try add(key,rk(p+6))
                default:
                    guard len>=12, len%6==0, col+len/6-2<256, try b.word(end-2)==col+len/6-2 else { throw invalid }
                    for i in 0..<(len/6-1) { try add(key+i,rk(p+6+i*6)) }
                }
            }
            p = end
        }
        throw invalid
    }
}

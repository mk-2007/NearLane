using System;
using System.Diagnostics;
using System.IO;
using System.Net;
using System.Net.Security;
using System.Net.Sockets;
using System.Security.Authentication;
using System.Security.Cryptography;
using System.Security.Cryptography.X509Certificates;
using System.Text;

public static class InstantTransfer {
    const int Block = 1024 * 1024;
    static readonly Encoding Utf8 = new UTF8Encoding(false, true);
    static string Hex(byte[] bytes) => Convert.ToHexString(bytes);
    static bool Approved(string prompt) {
        Console.WriteLine(prompt + " Type YES to approve.");
        return Console.ReadLine() == "YES";
    }
    static void Configure(TcpClient client) {
        client.ReceiveTimeout = 120000;
        client.SendTimeout = 120000;
    }
    static byte[] Copy(Stream source, Stream target, long length) {
        using var hash = IncrementalHash.CreateHash(HashAlgorithmName.SHA256);
        byte[] buffer = new byte[Block];
        long done = 0;
        var watch = Stopwatch.StartNew();
        long last = 0;
        while (done < length) {
            int n = source.Read(buffer, 0, (int)Math.Min(Block, length - done));
            if (n == 0) throw new EndOfStreamException();
            target.Write(buffer, 0, n);
            hash.AppendData(buffer, 0, n);
            done += n;
            if (watch.ElapsedMilliseconds - last >= 1000) {
                Console.WriteLine($"{done:N0} / {length:N0} bytes   {done / 1e6 / watch.Elapsed.TotalSeconds:F1} MB/s");
                last = watch.ElapsedMilliseconds;
            }
        }
        return hash.GetHashAndReset();
    }
    public static void Receive(IPAddress address, string destination) {
        if (address.AddressFamily != AddressFamily.InterNetwork || address.Equals(IPAddress.Any))
            throw new ArgumentException("Select a specific local IPv4 address.");
        if (File.Exists(destination) || !Directory.Exists(Path.GetDirectoryName(destination)))
            throw new IOException("Choose a new filename in an existing folder.");
        using var key = ECDsa.Create(ECCurve.NamedCurves.nistP256);
        var request = new CertificateRequest("CN=Instant", key, HashAlgorithmName.SHA256);
        using var cert = request.CreateSelfSigned(DateTimeOffset.UtcNow.AddMinutes(-1), DateTimeOffset.UtcNow.AddDays(1));
        byte[] token = RandomNumberGenerator.GetBytes(32);
        var listener = new TcpListener(address, 0);
        listener.Start(1);
        using var expiry = new System.Threading.CancellationTokenSource(TimeSpan.FromMinutes(2));
        string temp = Path.Combine(Path.GetDirectoryName(destination), "." + Guid.NewGuid() + ".partial");
        bool created = false;
        try {
            Console.WriteLine("Share this single-use invitation privately with the sender within two minutes.");
            Console.WriteLine($"instant1/{address}/{((IPEndPoint)listener.LocalEndpoint).Port}/{Hex(SHA256.HashData(cert.RawData))}/{Hex(token)}");
            using var client = listener.AcceptTcpClientAsync(expiry.Token).AsTask().GetAwaiter().GetResult();
            listener.Stop();
            Configure(client);
            using var stream = new SslStream(client.GetStream());
            stream.AuthenticateAsServerAsync(new SslServerAuthenticationOptions {
                ServerCertificate = cert, EnabledSslProtocols = SslProtocols.Tls13
            }, expiry.Token).GetAwaiter().GetResult();
            byte[] presented = new byte[32];
            stream.ReadExactlyAsync(presented.AsMemory(), expiry.Token).AsTask().GetAwaiter().GetResult();
            if (!CryptographicOperations.FixedTimeEquals(presented, token)) throw new IOException("Invalid invitation.");
            using var reader = new BinaryReader(stream, Utf8, true);
            int nameLength = reader.ReadUInt16();
            if (nameLength < 1 || nameLength > 1024) throw new IOException("Invalid filename.");
            string name = Utf8.GetString(reader.ReadBytes(nameLength));
            foreach (char c in name)
                if (char.IsControl(c) || char.GetUnicodeCategory(c) == System.Globalization.UnicodeCategory.Format)
                    throw new IOException("Invalid filename.");
            long size = reader.ReadInt64();
            if (size < 0 || size > new DriveInfo(Path.GetPathRoot(destination)).AvailableFreeSpace)
                throw new IOException("Invalid size or insufficient space.");
            if (!Approved($"Incoming from {client.Client.RemoteEndPoint}: {name} ({size:N0} bytes). Save as {destination}?")) {
                stream.WriteByte(0); return;
            }
            byte[] actual;
            using (var output = new FileStream(temp, FileMode.CreateNew, FileAccess.Write, FileShare.None)) {
                created = true;
                stream.WriteByte(1);
                actual = Copy(stream, output, size);
                output.Flush(true);
            }
            if (!CryptographicOperations.FixedTimeEquals(actual, reader.ReadBytes(32))) throw new IOException("File verification failed.");
            File.Move(temp, destination);
            created = false;
            Console.WriteLine("Verified and saved: " + destination);
            stream.WriteByte(2);
        } finally {
            listener.Stop();
            if (created) File.Delete(temp);
        }
    }
    public static void Send(string path, string invite) {
        var parts = invite.Split('/');
        if (parts.Length != 5 || parts[0] != "instant1") throw new ArgumentException("Invalid invitation.");
        var address = IPAddress.Parse(parts[1]);
        int port = int.Parse(parts[2]);
        byte[] pin = Convert.FromHexString(parts[3]), token = Convert.FromHexString(parts[4]);
        if (pin.Length != 32 || token.Length != 32) throw new ArgumentException("Invalid invitation.");
        using var file = File.OpenRead(path);
        long size = file.Length;
        if (!Approved($"Send {Path.GetFileName(path)} ({size:N0} bytes) to {address}?")) return;
        using var client = new TcpClient();
        Configure(client);
        using var timeout = new System.Threading.CancellationTokenSource(TimeSpan.FromMinutes(2));
        client.ConnectAsync(address, port, timeout.Token).AsTask().GetAwaiter().GetResult();
        using var stream = new SslStream(client.GetStream(), false, (s, cert, chain, errors) =>
            cert != null && CryptographicOperations.FixedTimeEquals(pin, SHA256.HashData(cert.GetRawCertData())));
        stream.AuthenticateAsClientAsync(new SslClientAuthenticationOptions {
            TargetHost = "Instant", EnabledSslProtocols = SslProtocols.Tls13
        }, timeout.Token).GetAwaiter().GetResult();
        using var writer = new BinaryWriter(stream, Utf8, true);
        writer.Write(token);
        byte[] name = Utf8.GetBytes(Path.GetFileName(path));
        writer.Write(checked((ushort)name.Length));
        writer.Write(name);
        writer.Write(size);
        writer.Flush();
        if (stream.ReadByte() != 1) throw new IOException("Receiver did not accept.");
        writer.Write(Copy(file, stream, size));
        writer.Flush();
        if (stream.ReadByte() != 2) throw new IOException("No verified delivery receipt.");
        Console.WriteLine("Receiver verified and saved the file.");
    }
}

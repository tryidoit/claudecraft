package dev.claudecraft;
import com.google.gson.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
/** stdio MCP server run by Claude Desktop; forwards tool calls to the game. */
public final class Bridge {
  static boolean fresh = true;
  public static void main(String[] a) throws Exception {
    Path conn = Path.of(a[0]);
    BufferedReader in = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));
    PrintStream out = new PrintStream(new FileOutputStream(FileDescriptor.out), true, "UTF-8");
    String line;
    while ((line = in.readLine()) != null) {
      try {
        JsonObject m = JsonParser.parseString(line).getAsJsonObject();
        if (!m.has("id") || !m.has("method")) continue;
        JsonObject res = new JsonObject();
        String method = m.get("method").getAsString();
        if (method.equals("initialize")) {
          fresh = true;
          res = JsonParser.parseString("{'capabilities':{'tools':{}},'serverInfo':{'name':'claudecraft','version':'0.1.0'}}".replace((char)39,(char)34)).getAsJsonObject();
          res.addProperty("protocolVersion", m.getAsJsonObject("params").get("protocolVersion").getAsString());
          res.addProperty("instructions", Tools.HELP);
        } else if (method.equals("tools/list")) res.add("tools", JsonParser.parseString(Tools.list()));
        else if (method.equals("tools/call")) res = call(conn, m.getAsJsonObject("params"));
        JsonObject r = new JsonObject();
        r.addProperty("jsonrpc", "2.0"); r.add("id", m.get("id")); r.add("result", res);
        out.print(r.toString()); out.print((char)10); out.flush();
      } catch (Exception e) { System.err.println(e); }
    }
  }
  static JsonObject call(Path conn, JsonObject params) {
    JsonObject item = new JsonObject();
    boolean error = false;
    try {
      JsonObject c = JsonParser.parseString(Files.readString(conn)).getAsJsonObject();
      try (Socket s = new Socket()) {
        s.connect(new InetSocketAddress(InetAddress.getLoopbackAddress(), c.get("port").getAsInt()), 3000);
        s.setSoTimeout(200000);
        JsonObject q = new JsonObject();
        q.add("token", c.get("token")); q.add("tool", params.get("name")); q.addProperty("fresh", fresh);
        q.add("args", params.has("arguments") ? params.get("arguments") : new JsonObject());
        Writer w = new OutputStreamWriter(s.getOutputStream(), StandardCharsets.UTF_8);
        w.write(q.toString()); w.write(10); w.flush();
        String reply = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8)).readLine();
        item = JsonParser.parseString(reply).getAsJsonObject();
        fresh = false;
      }
    } catch (Exception e) {
      error = true; item.addProperty("type", "text");
      item.addProperty("text", "Game not reachable. Start Minecraft with ClaudeCraft and join a world. (" + e.getClass().getSimpleName() + ")");
    }
    JsonArray arr = new JsonArray(); arr.add(item);
    JsonObject r = new JsonObject(); r.add("content", arr); r.addProperty("isError", error);
    return r;
  }
}

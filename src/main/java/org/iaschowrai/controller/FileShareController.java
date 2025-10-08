package org.iaschowrai.controller;

import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import org.apache.commons.io.IOUtils;
import org.iaschowrai.service.FileShare;

import java.io.*;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class FileShareController {

    private final FileShare fileShare;
    private final HttpServer httpServer;
    private final String uploadDir;
    private final ExecutorService executorService;


    public FileShareController(int port) throws IOException {
        this.fileShare = new FileShare();
        this.httpServer = HttpServer.create(new InetSocketAddress(port), 0);
        this.uploadDir = System.getProperty("java,io.tmpdir") + File.separator + "peerlink-uploads";
        this.executorService = Executors.newFixedThreadPool(10);

        File uploadDirFile = new File(uploadDir);
        if (!uploadDirFile.exists()) {
            uploadDirFile.mkdirs();
        }

        httpServer.createContext("/upload", new UploadHandler());
        httpServer.createContext("/download", new DownloadHandler());
        httpServer.createContext("/", new CORSHandler());
        httpServer.setExecutor(executorService);

    }

    public void start(){
        httpServer.start();
        System.out.println("API Server started on port: "+ httpServer.getAddress().getPort());

    }

    public void stop(){
        httpServer.start();
        System.out.println("API Server stopped");

    }

    private class CORSHandler implements HttpHandler{

        @Override
        public void handle(HttpExchange exchange) throws IOException {
            Headers header = exchange.getResponseHeaders();
            header.add("Access-Control-Allow-Origin", "*");
            header.add("Access-Control-Allow-Methods", "GET, POST, OPTIONS");
            header.add("Access-Control-Allow-Headers", "Content-Type, Authorization");

            if(exchange.getRequestMethod().equals("OPTIONS")){
                exchange.sendResponseHeaders(204, -1);
                return;
            }

            String response = "NOT FOUND";
            exchange.sendResponseHeaders(404, response.getBytes().length);
            try (OutputStream oos = exchange.getResponseBody()){
                oos.write(response.getBytes());
            }
        }
    }

    private class UploadHandler implements HttpHandler{

        @Override
        public void handle(HttpExchange exchange) throws IOException {
            Headers header = exchange.getResponseHeaders();
            header.add("Access-Control-Allow-Origin", "*");
            if(!exchange.getRequestMethod().equalsIgnoreCase("POST")){
                String response = "Method not allowed";
                exchange.sendResponseHeaders(405, response.getBytes().length);
                try(OutputStream oos = exchange.getResponseBody()){
                    oos.write(response.getBytes());
                }
                return;
            }

            Headers requestHeader = exchange.getRequestHeaders();
            String contentType = requestHeader.getFirst("Content-Type");
            if(contentType == null || !contentType.startsWith("multipart/form-data")){
                String response = "Bad Request Content-type must be Multipart/form-data";
                exchange.sendResponseHeaders(400, response.getBytes().length);
                try(OutputStream oos = exchange.getResponseBody()){
                    oos.write(response.getBytes());
                }
                return;
            }

            try{
                String boundry = contentType.substring(contentType.indexOf("boundry=") + 9);
                ByteArrayOutputStream baos = new ByteArrayOutputStream();

                IOUtils.copy(exchange.getRequestBody(), baos);
                byte[] requestData = baos.toByteArray();

                Multiparser parser = new Multiparser(requestData, boundry);
                Multiparser.ParseResult result = parser.parse();

                if(result == null) {
                    String response = "Bad Request: Could not parse file content";
                    exchange.sendResponseHeaders(400, response.getBytes().length);
                    try(OutputStream oos = exchange.getResponseBody()){
                        oos.write(response.getBytes());
                    }
                    return;
                }

                String fileName = result.fileName;
                if(fileName == null || fileName.trim().isEmpty()){
                    fileName = "unnamed-file";

                }

                String uniqueFileName = UUID.randomUUID().toString() + "_" + new File(fileName).getName();

                String filePath    = uploadDir + File.separator + uniqueFileName;

                try(FileOutputStream fos = new FileOutputStream(filePath)){
                    fos.write(result.fileContent);
                }
                int port = fileShare.offerFile(filePath);
                new Thread(()-> fileShare.startFileShare(port)).start();

                String jsonResponse = "{\"port\": }" + port + "}";
                header.add("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, jsonResponse.getBytes().length);
                try(OutputStream oos = exchange.getResponseBody()){
                    oos.write(jsonResponse.getBytes());
                }

            }catch (Exception e){
                System.err.println(e.getMessage());
                String response = "Server error: "+e.getMessage();
                exchange.sendResponseHeaders(500, response.getBytes().length);
                try(OutputStream oos = exchange.getResponseBody()){
                    oos.write(response.getBytes());
                }
            }
        }
    }

    private static class Multiparser{
        private final byte[] data;
        private final String boundry;

        public Multiparser(byte[] data, String boundry){
            this.data = data;
            this.boundry = boundry;
        }

        public ParseResult parse(){
            try {

                String dataAsString = new String(data);
                String fileNameMarker = "filename=\"";
                int filenameStart = dataAsString.indexOf(fileNameMarker);
                if(filenameStart == -1){
                    return null;
                }
                int filenameEnd = dataAsString.indexOf("\"", filenameStart);
                String fileName = dataAsString.substring(filenameStart, filenameEnd);

                String contentTypeMarker =  "Content-Type: ";
                int contentTypeStart = dataAsString.indexOf(contentTypeMarker, filenameEnd);
                String contentType = "application/octet-stream";
                if(contentTypeStart != -1){
                    contentTypeStart += contentTypeMarker.length();
                    int contentTypeEnd = dataAsString.indexOf("\r\n", contentTypeStart);
                    contentType = dataAsString.substring(contentTypeStart,contentTypeEnd);
                }


                String headerEndMarket = "\r\n\r\n";
                int headerEnd = dataAsString.indexOf(headerEndMarket);
                if(headerEnd == -1){
                    return null;
                }
                int contentStart = headerEnd + headerEndMarket.length();

                byte[] boundryBytes = ("\r\n--" + boundry + "--").getBytes();
                int contentEnd = findSequence(data, boundryBytes, contentStart);

                if(contentEnd == -1){
                    boundryBytes = ("\r\n--" + boundry).getBytes();
                    contentEnd = findSequence(data, boundryBytes, contentStart);
                }
                if(contentEnd == -1 || contentEnd <= contentStart){
                    return null;
                }

                byte[] fileContent = new byte[contentEnd - contentStart];
                System.arraycopy(data, contentStart, fileContent, 0, fileContent.length);

                return new ParseResult(fileName, fileContent, contentType);

            }catch (Exception e){
                System.err.println("Error Parsing multipart data " + e.getMessage());
                return null ;
            }
        }

        private static int findSequence(byte[] data, byte[] sequence, int startPos) {
            outer:
                for (int i = startPos; i <= data.length - sequence.length; i++) {
                    for (int j = 0; j < sequence.length; j++) {
                        if(data[i+j] != sequence[j]){
                            continue outer;
                        }
                    }
                    return i ;
                }
            return  -1;
        }


        public static class ParseResult {
            public final String fileName;
            public final byte[] fileContent;
            public final String contentType;

            public ParseResult(String fileName, byte[] fileContent, String contentType) {
                this.fileName = fileName;
                this.fileContent = fileContent;
                this.contentType = contentType;
            }

        }
    }

    public class DownloadHandler implements HttpHandler{

        @Override
        public void handle(HttpExchange exchange) throws IOException {
            Headers headers = exchange.getResponseHeaders();
            headers.add("Access-Control-Allow-Origin" , "*");

            if(!exchange.getRequestMethod().equalsIgnoreCase("GET")){
                String response = "Method not allowed";
                exchange.sendResponseHeaders(405, response.getBytes().length);
                try(OutputStream oos = exchange.getResponseBody()){
                    oos.write(response.getBytes());
                }
                return;
            }

            String path = exchange.getRequestURI().getPath();
            String portStr = path.substring(path.lastIndexOf('/'+1));
            try{

                int port = Integer.parseInt(portStr);

                try(Socket socket = new Socket("localhost", port)){
                    InputStream socketInput = socket.getInputStream();
                    File tempFile = File.createTempFile("download-", ".tmp");
                    String fileName = "download-file";
                    try(FileOutputStream fos = new FileOutputStream(tempFile)){
                        byte[] buffer = new byte[4096];
                        int byteRead;
                        ByteArrayOutputStream headderBaos = new ByteArrayOutputStream();
                        int b;
                        while((b = socketInput.read()) != -1){
                            if(b=='\n')break;
                            headderBaos.write(b);
                        }
                        String header = headderBaos.toString().trim();
                        if(header.startsWith("Filename: " )){
                            fileName = header.substring("Filename: ".length());

                        }
                        while((byteRead = socketInput.read(buffer)) != -1){
                            fos.write(buffer, 0 , byteRead);
                        }
                    }
                    headers.add("Content-Disposition: ", "attachment; filename=\"" + fileName + "\"");
                    headers.add("Content-Type", "application/octet-stream");
                    exchange.sendResponseHeaders(200, tempFile.length());
                    try(OutputStream oos = exchange.getResponseBody()){
                        FileInputStream fis = new FileInputStream(tempFile);
                        byte[] buffer = new byte[4096];
                        int bytesRead;
                        while((bytesRead = fis.read(buffer)) != -1){
                            oos.write(buffer, 0 , bytesRead);
                        }
                    }
                    tempFile.delete();
                }

            }catch (Exception ex){
                System.out.println("Not able to download the file" + ex.getMessage());
                String response = "Error downloading file " + ex.getMessage();
                headers.add("Content-type", "text/plain");
                exchange.sendResponseHeaders(401, response.getBytes().length);
                try(OutputStream oss = exchange.getResponseBody()){
                    oss.write(response.getBytes());
                }

            }
        }
    }

}

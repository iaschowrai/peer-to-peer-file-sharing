package org.iaschowrai.service;

import org.iaschowrai.utils.UploadUtils;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.HashMap;

public class FileShare {

    private HashMap<Integer, String> availableFiles;

    public FileShare(){
        availableFiles = new HashMap<>();
    }

    public int offerFile(String filePath){
        int port;

        while(true){
            port = UploadUtils.generateCode();
            if(!availableFiles.containsKey(port)){
                availableFiles.put(port, filePath);
                return port;
            }
        }
    } // add a edge case if the server is busy


    public void startFileShare(int port){
        String filePath = availableFiles.get(port);
        if(filePath == null){
            System.out.println("No file is associated with port: " + port);
            return;
        }

        try(ServerSocket serverSocket = new ServerSocket(port)){
            System.out.println("Serving file: " + new File(filePath).getName() + "On port" + port);
            Socket clientSocket = serverSocket.accept();
            System.out.println("Client Connection: " + clientSocket.getInetAddress());
            new Thread(new FileSenderHandler(clientSocket,filePath)).start();
        }catch (IOException ex){
            System.err.println("Error handling file server on port: " + port);
        }
    }

    public static class FileSenderHandler implements Runnable{

        private final Socket clientSocket;
        private final String filePath;

        public FileSenderHandler(Socket clientSocket, String filePath){
            this.clientSocket = clientSocket;
            this.filePath = filePath;
        }

        @Override
        public void run() {
            try(FileInputStream fis = new FileInputStream(filePath)){
                OutputStream outputStream = clientSocket.getOutputStream();
                String fileName = new File(filePath).getName();
                String header = "FileName" + fileName + "\n";
                outputStream.write(header.getBytes());

                byte[] buffer = new byte[4096];
                int byteRead;
                while((byteRead = fis.read(buffer)) != -1){
                    outputStream.write(buffer, 0, byteRead);
                }
                System.out.println("File " + fileName + " sent to " + clientSocket.getInetAddress());
            }catch (Exception ex){
                System.err.println("Error on sending file to the client " + ex.getMessage());
            }finally {
                try{
                    clientSocket.close();
                }catch (Exception ex){
                    System.err.println("Error on closing the socket " + ex.getMessage());
                }
            }

        }
    }


}

package org.iaschowrai;


import org.iaschowrai.controller.FileShareController;

public class App {
    public static void main(String[] args) {
        try {
            FileShareController fileShareController = new FileShareController(8080);
            fileShareController.start();
            System.out.println("Peer Link server started on port 8080");
            System.out.println("UI available at http://localhost:3000");
            Runtime.getRuntime().addShutdownHook(
                    new Thread(
                            () -> {
                                System.out.println("Shutting down the server");
                                fileShareController.start();
                            }
                    )
            );

            System.out.println("Press enter to top the server");
            System.in.read(); // homework to stop the server if someone press the enter
        } catch (Exception e){
            System.err.println("Failed to start the server at port 8080");
            e.printStackTrace();
        }
    }
}
/*
 * DemoApp.java - module: demo - author: XDSSWAR
 * A window with JuxPdfViewer in it, as a host program would use it.
 *
 * Copyright (c) XTREME SOFTWARE SOLUTIONS. All rights reserved.
 * This file is the property of XTREME SOFTWARE SOLUTIONS.
 */
package xss.it.juxviewer.demo;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import javafx.application.Application;
import javafx.scene.Scene;
import javafx.stage.Stage;

import xss.it.juxviewer.JuxPdfViewer;

/**
 * Opens the file named on the command line, if any. Any other PDF opens from the viewer's toolbar or by dropping it
 * on the window; theme, language and accent are in the viewer's own settings, under its menu.
 */
public final class DemoApp extends Application {

    @Override
    public void start(Stage stage) {
        JuxPdfViewer viewer = new JuxPdfViewer();
        viewer.setOnOpenLink(uri -> getHostServices().showDocument(uri));

        stage.titleProperty().bind(viewer.documentInfoProperty()
                .map(info -> info.name() + " - JuxPdfViewer").orElse("JuxPdfViewer"));
        stage.setScene(new Scene(viewer, 1200, 820));
        stage.show();

        List<String> args = getParameters().getRaw();
        if (!args.isEmpty()) {
            Path file = Path.of(args.getFirst());
            if (Files.isRegularFile(file)) {
                viewer.open(file);
            }
        }
    }

    /**
     * Starts the demo.
     *
     * @param args a PDF to open, optional
     */
    public static void main(String[] args) {
        launch(args);
    }
}

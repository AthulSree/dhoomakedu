package com.bruhmosuki.dhoomaKedu.Controller;

import com.bruhmosuki.dhoomaKedu.dto.ScanItemDto;
import com.bruhmosuki.dhoomaKedu.service.ScanRenamerService;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.File;
import java.io.IOException;
import java.util.*;

@Controller
@RequestMapping("/scan")
public class ScanRenamerController {

    private final ScanRenamerService scanRenamerService;

    public ScanRenamerController(ScanRenamerService scanRenamerService) {
        this.scanRenamerService = scanRenamerService;
    }

    @GetMapping("/manage")
    public String scanManage(Model model) {
        model.addAttribute("panelName", "Scan Sorter");

        String defaultSource = "/media/athul/USB STICK/SCAN_00";
        String defaultTarget = "/media/athul/USB STICK/SORTED_SCANS";

        File usbDir = new File(defaultSource);
        boolean usbAvailable = usbDir.exists() && usbDir.isDirectory();

        model.addAttribute("defaultSourceFolder", defaultSource);
        model.addAttribute("defaultTargetFolder", defaultTarget);
        model.addAttribute("usbAvailable", usbAvailable);

        return "scan_renamer";
    }

    @PostMapping("/api/list-folder")
    @ResponseBody
    public ResponseEntity<Map<String, Object>> listFolder(@RequestBody Map<String, String> payload) {
        Map<String, Object> response = new HashMap<>();
        try {
            String folderPath = payload.get("folderPath");
            if (folderPath == null || folderPath.trim().isEmpty()) {
                response.put("success", false);
                response.put("error", "Source folder path is required");
                return ResponseEntity.badRequest().body(response);
            }
            List<Map<String, String>> files = scanRenamerService.listPdfFilesInFolder(folderPath.trim());
            response.put("success", true);
            response.put("files", files);
            return ResponseEntity.ok(response);
        } catch (Exception e) {
            response.put("success", false);
            response.put("error", e.getMessage());
            return ResponseEntity.internalServerError().body(response);
        }
    }

    @PostMapping("/api/analyze-single")
    @ResponseBody
    public ResponseEntity<Map<String, Object>> analyzeSingle(@RequestBody Map<String, Object> payload) {
        Map<String, Object> response = new HashMap<>();
        try {
            String filePath = (String) payload.get("filePath");
            Object idxObj = payload.get("index");
            String itemId = "item_" + (idxObj != null ? idxObj.toString() : "0");

            ScanItemDto item = scanRenamerService.analyzeSinglePdfPath(filePath, itemId);
            response.put("success", true);
            response.put("item", item);
            return ResponseEntity.ok(response);
        } catch (Exception e) {
            response.put("success", false);
            response.put("error", e.getMessage());
            return ResponseEntity.internalServerError().body(response);
        }
    }

    @PostMapping("/api/checklist")
    @ResponseBody
    public ResponseEntity<Map<String, Object>> getChecklist(@RequestBody Map<String, Object> payload) {
        Map<String, Object> response = new HashMap<>();
        try {
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> rawItems = (List<Map<String, Object>>) payload.get("items");
            List<ScanItemDto> items = rawItems != null ? convertRawItems(rawItems) : Collections.emptyList();
            List<Map<String, Object>> checklist = scanRenamerService.buildCompletenessChecklist(items);
            response.put("success", true);
            response.put("checklist", checklist);
            return ResponseEntity.ok(response);
        } catch (Exception e) {
            response.put("success", false);
            response.put("error", e.getMessage());
            return ResponseEntity.internalServerError().body(response);
        }
    }

    @PostMapping("/api/analyze-folder")
    @ResponseBody
    public ResponseEntity<Map<String, Object>> analyzeFolder(@RequestBody Map<String, String> payload) {
        Map<String, Object> response = new HashMap<>();
        try {
            String folderPath = payload.get("folderPath");
            if (folderPath == null || folderPath.trim().isEmpty()) {
                response.put("success", false);
                response.put("error", "Source folder path is required");
                return ResponseEntity.badRequest().body(response);
            }

            List<ScanItemDto> items = scanRenamerService.scanAndAnalyzeFolder(folderPath.trim());
            List<Map<String, Object>> checklist = scanRenamerService.buildCompletenessChecklist(items);
            response.put("success", true);
            response.put("items", items);
            response.put("checklist", checklist);
            response.put("total", items.size());
            return ResponseEntity.ok(response);
        } catch (Exception e) {
            response.put("success", false);
            response.put("error", e.getMessage());
            return ResponseEntity.internalServerError().body(response);
        }
    }

    @PostMapping("/api/upload-and-analyze")
    @ResponseBody
    public ResponseEntity<Map<String, Object>> uploadAndAnalyze(
            @RequestParam("files") MultipartFile[] files,
            @RequestParam(value = "sessionId", required = false) String sessionId) {
        Map<String, Object> response = new HashMap<>();
        try {
            if (files == null || files.length == 0) {
                response.put("success", false);
                response.put("error", "No files uploaded");
                return ResponseEntity.badRequest().body(response);
            }

            if (sessionId == null || sessionId.isBlank()) {
                sessionId = UUID.randomUUID().toString();
            }
            List<ScanItemDto> items = scanRenamerService.analyzeUploadedFiles(files, sessionId);
            List<Map<String, Object>> checklist = scanRenamerService.buildCompletenessChecklist(items);

            response.put("success", true);
            response.put("sessionId", sessionId);
            response.put("items", items);
            response.put("checklist", checklist);
            response.put("total", items.size());
            return ResponseEntity.ok(response);
        } catch (Exception e) {
            response.put("success", false);
            response.put("error", e.getMessage());
            return ResponseEntity.internalServerError().body(response);
        }
    }

    @PostMapping("/api/organize")
    @ResponseBody
    public ResponseEntity<Map<String, Object>> organizeFiles(@RequestBody Map<String, Object> payload) {
        Map<String, Object> response = new HashMap<>();
        try {
            String targetFolder = (String) payload.get("targetFolder");
            Boolean moveFiles = (Boolean) payload.getOrDefault("moveFiles", false);

            @SuppressWarnings("unchecked")
            List<Map<String, Object>> rawItems = (List<Map<String, Object>>) payload.get("items");

            if (targetFolder == null || targetFolder.trim().isEmpty()) {
                response.put("success", false);
                response.put("error", "Target folder path is required");
                return ResponseEntity.badRequest().body(response);
            }

            if (rawItems == null || rawItems.isEmpty()) {
                response.put("success", false);
                response.put("error", "No items provided for organization");
                return ResponseEntity.badRequest().body(response);
            }

            List<ScanItemDto> items = convertRawItems(rawItems);
            Map<String, Object> result = scanRenamerService.organizeToDirectory(items, targetFolder.trim(), Boolean.TRUE.equals(moveFiles));

            response.put("success", true);
            response.put("result", result);
            return ResponseEntity.ok(response);
        } catch (Exception e) {
            response.put("success", false);
            response.put("error", e.getMessage());
            return ResponseEntity.internalServerError().body(response);
        }
    }

    @PostMapping("/api/download-zip")
    public ResponseEntity<byte[]> downloadZip(@RequestBody Map<String, Object> payload) {
        try {
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> rawItems = (List<Map<String, Object>>) payload.get("items");

            if (rawItems == null || rawItems.isEmpty()) {
                return ResponseEntity.badRequest().build();
            }

            List<ScanItemDto> items = convertRawItems(rawItems);
            byte[] zipBytes = scanRenamerService.createRenamedZip(items);

            return ResponseEntity.ok()
                    .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"Renamed_MPR_Scans.zip\"")
                    .contentType(MediaType.APPLICATION_OCTET_STREAM)
                    .body(zipBytes);
        } catch (Exception e) {
            e.printStackTrace();
            return ResponseEntity.internalServerError().build();
        }
    }

    private List<ScanItemDto> convertRawItems(List<Map<String, Object>> rawList) {
        List<ScanItemDto> items = new ArrayList<>();
        for (Map<String, Object> m : rawList) {
            ScanItemDto item = new ScanItemDto();
            item.setId((String) m.get("id"));
            item.setOriginalFileName((String) m.get("originalFileName"));
            item.setOriginalFilePath((String) m.get("originalFilePath"));
            item.setDocType((String) m.get("docType"));
            item.setWoNumber((String) m.get("woNumber"));
            item.setProjectNo((String) m.get("projectNo"));
            item.setEmployeeName((String) m.get("employeeName"));
            item.setProposedFileName((String) m.get("proposedFileName"));
            item.setStatus((String) m.get("status"));
            item.setSnippet((String) m.get("snippet"));
            item.setTempStoragePath((String) m.get("tempStoragePath"));

            Object sel = m.get("selected");
            item.setSelected(sel == null || Boolean.TRUE.equals(sel));
            items.add(item);
        }
        return items;
    }
}

package com.bruhmosuki.dhoomaKedu.service;

import com.bruhmosuki.dhoomaKedu.dto.ScanItemDto;
import com.bruhmosuki.dhoomaKedu.entity.employee;
import com.bruhmosuki.dhoomaKedu.entity.workorder;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

@Service
public class ScanRenamerService {

    private final employeeService theEmployeeService;
    private final workorderService theWorkorderService;

    private final String tesseractBinary;
    private final String pdftoppmBinary;
    private final Map<String, String> ocrEnv;

    public ScanRenamerService(employeeService theEmployeeService, workorderService theWorkorderService) {
        this.theEmployeeService = theEmployeeService;
        this.theWorkorderService = theWorkorderService;

        // Auto-detect OCR and PDF tools
        this.pdftoppmBinary = resolveBinary("pdftoppm", Arrays.asList("/usr/bin/pdftoppm", "/usr/local/bin/pdftoppm"));
        this.tesseractBinary = resolveBinary("tesseract", Arrays.asList(
                "/usr/bin/tesseract",
                "/usr/local/bin/tesseract",
                System.getProperty("user.home") + "/.local/usr/bin/tesseract"
        ));

        // Configure environment for Tesseract if in ~/.local
        this.ocrEnv = new HashMap<>();
        String userHome = System.getProperty("user.home");
        String localLib = userHome + "/.local/usr/lib/x86_64-linux-gnu";
        String localTessdata = userHome + "/.local/usr/share/tesseract-ocr/5/tessdata";
        String localBin = userHome + "/.local/usr/bin";

        if (new File(localTessdata).exists()) {
            this.ocrEnv.put("TESSDATA_PREFIX", localTessdata);
        }
        if (new File(localLib).exists()) {
            String existingLd = System.getenv("LD_LIBRARY_PATH");
            this.ocrEnv.put("LD_LIBRARY_PATH", localLib + (existingLd != null ? ":" + existingLd : ""));
        }
        String existingPath = System.getenv("PATH");
        this.ocrEnv.put("PATH", localBin + (existingPath != null ? ":" + existingPath : ""));
        this.ocrEnv.put("OMP_THREAD_LIMIT", "1");
    }

    private String resolveBinary(String name, List<String> candidatePaths) {
        for (String p : candidatePaths) {
            File f = new File(p);
            if (f.exists() && f.canExecute()) {
                return f.getAbsolutePath();
            }
        }
        return name; // fallback to PATH lookup
    }

    /**
     * Scans and analyzes all PDF files in a given directory on the server / mounted USB.
     */
    public List<ScanItemDto> scanAndAnalyzeFolder(String folderPath) {
        File dir = new File(folderPath);
        if (!dir.exists() || !dir.isDirectory()) {
            throw new IllegalArgumentException("Directory does not exist or is not a folder: " + folderPath);
        }

        File[] files = dir.listFiles((d, name) -> name.toLowerCase().endsWith(".pdf"));
        if (files == null || files.length == 0) {
            return Collections.emptyList();
        }

        Arrays.sort(files, Comparator.comparing(File::getName));

        // Cache DB data for fast in-memory matching
        List<workorder> allWorkorders = theWorkorderService.findAll();
        List<employee> allEmployees = theEmployeeService.findAll();

        ExecutorService executor = Executors.newFixedThreadPool(Math.min(4, files.length));
        List<Future<ScanItemDto>> futures = new ArrayList<>();

        for (int i = 0; i < files.length; i++) {
            File f = files[i];
            String itemId = "item_" + i;
            futures.add(executor.submit(() -> analyzeSinglePdf(f, itemId, allWorkorders, allEmployees)));
        }

        List<ScanItemDto> results = new ArrayList<>();
        for (Future<ScanItemDto> fut : futures) {
            try {
                results.add(fut.get());
            } catch (Exception e) {
                // Log and continue
                e.printStackTrace();
            }
        }
        executor.shutdown();

        return results;
    }

    /**
     * Lists all PDF files in a folder without running OCR yet (used for real-time progress bar).
     */
    public List<Map<String, String>> listPdfFilesInFolder(String folderPath) {
        File dir = new File(folderPath);
        if (!dir.exists() || !dir.isDirectory()) {
            throw new IllegalArgumentException("Directory does not exist or is not a folder: " + folderPath);
        }

        File[] files = dir.listFiles((d, name) -> name.toLowerCase().endsWith(".pdf"));
        if (files == null || files.length == 0) {
            return Collections.emptyList();
        }

        Arrays.sort(files, Comparator.comparing(File::getName));
        List<Map<String, String>> list = new ArrayList<>();
        for (File f : files) {
            Map<String, String> info = new LinkedHashMap<>();
            info.put("fileName", f.getName());
            info.put("filePath", f.getAbsolutePath());
            list.add(info);
        }
        return list;
    }

    /**
     * Analyzes a single PDF file by path (used for incremental progress tracking).
     */
    public ScanItemDto analyzeSinglePdfPath(String filePath, String itemId) {
        File f = new File(filePath);
        if (!f.exists() || !f.isFile()) {
            throw new IllegalArgumentException("File not found: " + filePath);
        }
        List<workorder> allWorkorders = theWorkorderService.findAll();
        List<employee> allEmployees = theEmployeeService.findAll();
        return analyzeSinglePdf(f, itemId, allWorkorders, allEmployees);
    }

    /**
     * Saves uploaded MultipartFiles into a temporary session folder and analyzes them.
     */
    public List<ScanItemDto> analyzeUploadedFiles(MultipartFile[] files, String sessionId) throws IOException {
        Path sessionDir = getSessionDirectory(sessionId);
        Files.createDirectories(sessionDir);

        List<workorder> allWorkorders = theWorkorderService.findAll();
        List<employee> allEmployees = theEmployeeService.findAll();

        List<ScanItemDto> results = new ArrayList<>();
        for (int i = 0; i < files.length; i++) {
            MultipartFile mf = files[i];
            if (mf.isEmpty()) continue;

            String originalName = mf.getOriginalFilename();
            if (originalName == null) originalName = "upload_" + i + ".pdf";

            Path targetPath = sessionDir.resolve(originalName);
            mf.transferTo(targetPath.toFile());

            String itemId = "upload_" + i;
            ScanItemDto item = analyzeSinglePdf(targetPath.toFile(), itemId, allWorkorders, allEmployees);
            item.setTempStoragePath(targetPath.toAbsolutePath().toString());
            results.add(item);
        }

        return results;
    }

    /**
     * Core OCR and pattern recognition method on a single PDF.
     */
    public ScanItemDto analyzeSinglePdf(File pdfFile, String itemId, List<workorder> allWorkorders, List<employee> allEmployees) {
        ScanItemDto item = new ScanItemDto();
        item.setId(itemId);
        item.setOriginalFileName(pdfFile.getName());
        item.setOriginalFilePath(pdfFile.getAbsolutePath());
        item.setFileSizeBytes(pdfFile.length());
        item.setSelected(true);

        String ocrText = extractTextFromPdfPage(pdfFile);

        // 1. Detect Document Type
        String docType = "UNKNOWN";
        String upperText = ocrText.toUpperCase();

        if (upperText.contains("MONTHLY PERFORMANCE") || upperText.contains("MONTHLY SERVICE PERFORMANCE") ||
                upperText.contains("MPR FOR THE") || upperText.contains("PERFORMANCE OF THE ABOVE RESOURCE") ||
                upperText.contains("AKAL INFORMATION")) {
            docType = "MPR";
        } else if (upperText.contains("LEAVE ADJUSTMENT") || upperText.contains("THIS LETTER CERTIFIES THAT") ||
                upperText.contains("REQUESTED TO ADJUST THE SAME")) {
            docType = "LAC";
        } else if (upperText.contains("ATTENDANCE") || upperText.contains("TIME SHEET")) {
            docType = "ATTENDANCE";
        }
        item.setDocType(docType);

        // 2. Extract Work Order (Pattern: M followed by 7 digits)
        Matcher woMatcher = Pattern.compile("M\\d{7}").matcher(ocrText);
        String detectedWo = woMatcher.find() ? woMatcher.group(0) : null;
        item.setWoNumber(detectedWo);

        // 3. Extract Project Number (Pattern: S/$/2 followed by digits + letters)
        Matcher prjMatcher = Pattern.compile("[S$]\\d{6}[A-Z]{4}").matcher(ocrText);
        String detectedPrj = prjMatcher.find() ? prjMatcher.group(0).replace("$", "S") : null;
        item.setProjectNo(detectedPrj);

        // 4. Match with database (Work Order, Project, and Employee)
        workorder matchedWo = null;
        employee matchedEmp = null;

        // First attempt: match by exact Work Order number
        if (detectedWo != null && allWorkorders != null) {
            for (workorder wo : allWorkorders) {
                if (detectedWo.equalsIgnoreCase(wo.getWoNumber())) {
                    matchedWo = wo;
                    matchedEmp = wo.getEmpId();
                    break;
                }
            }
        }

        // Second attempt: match by Project number if WO not matched
        if (matchedWo == null && detectedPrj != null && allWorkorders != null) {
            for (workorder wo : allWorkorders) {
                if (detectedPrj.equalsIgnoreCase(wo.getProjectNo())) {
                    matchedWo = wo;
                    matchedEmp = wo.getEmpId();
                    break;
                }
            }
        }

        // Third attempt: match by Employee Name in OCR text
        if (matchedEmp == null && allEmployees != null) {
            for (employee emp : allEmployees) {
                String fullName = (emp.getFirst_name() + " " + emp.getLast_name()).trim().toUpperCase();
                String firstName = emp.getFirst_name().trim().toUpperCase();

                if (!fullName.isEmpty() && upperText.contains(fullName)) {
                    matchedEmp = emp;
                    break;
                } else if (firstName.length() > 3 && upperText.contains(firstName)) {
                    matchedEmp = emp;
                    break;
                }
            }
            if (matchedEmp != null && allWorkorders != null) {
                for (workorder wo : allWorkorders) {
                    if (wo.getEmpId().getId().equals(matchedEmp.getId())) {
                        matchedWo = wo;
                        break;
                    }
                }
            }
        }

        // 5. Populate Result Details & Proposed Name
        if (matchedEmp != null) {
            String empFullName = (matchedEmp.getFirst_name() + " " + matchedEmp.getLast_name()).trim();
            item.setEmpId(matchedEmp.getId());
            item.setEmployeeName(empFullName);
            item.setStatus("MATCHED");

            if (matchedWo != null) {
                item.setAgency(matchedWo.getAgency());
                if (item.getWoNumber() == null) item.setWoNumber(matchedWo.getWoNumber());
                if (item.getProjectNo() == null) item.setProjectNo(matchedWo.getProjectNo());

                // Agency-aware rule: AKAL employees only have MPR (never LAC)
                if ("AKAL".equalsIgnoreCase(matchedWo.getAgency())) {
                    if ("UNKNOWN".equals(docType) || "LAC".equals(docType)) {
                        docType = "MPR";
                        item.setDocType(docType);
                    }
                }
            }

            // Standard naming: e.g. "ATHUL SREEKUMAR_MPR.pdf"
            String cleanName = sanitizeFileName(empFullName);
            String proposedName = cleanName + "_" + docType + ".pdf";
            item.setProposedFileName(proposedName);
        } else {
            item.setStatus(detectedWo != null || detectedPrj != null ? "PARTIAL" : "UNMATCHED");
            item.setEmployeeName("Unknown");
            String proposedName = pdfFile.getName();
            if (!"UNKNOWN".equals(docType)) {
                String base = pdfFile.getName().replaceFirst("(?i)\\.pdf$", "");
                proposedName = base + "_" + docType + ".pdf";
            }
            item.setProposedFileName(proposedName);
        }

        // Create a short snippet for review
        String snippet = ocrText.replaceAll("\\s+", " ").trim();
        if (snippet.length() > 140) snippet = snippet.substring(0, 140) + "...";
        item.setSnippet(snippet);

        return item;
    }

    /**
     * Renders Page 1 of PDF using pdftoppm, then runs Tesseract OCR.
     */
    private String extractTextFromPdfPage(File pdfFile) {
        File tempPng = null;
        File tempPrefix = null;
        File tempTxt = null;

        try {
            tempPrefix = File.createTempFile("ocr_render_", "");
            String prefixPath = tempPrefix.getAbsolutePath();
            tempPrefix.delete(); // pdftoppm appends -1.png

            // 1. Render Page 1 to PNG (150 DPI is optimal speed/quality)
            ProcessBuilder ppmPb = new ProcessBuilder(
                    pdftoppmBinary, "-png", "-r", "150", "-f", "1", "-l", "1",
                    pdfFile.getAbsolutePath(), prefixPath
            );
            ppmPb.redirectErrorStream(true);
            ppmPb.redirectOutput(ProcessBuilder.Redirect.DISCARD);
            Process ppmProc = ppmPb.start();
            boolean ppmDone = ppmProc.waitFor(15, TimeUnit.SECONDS);
            if (!ppmDone) {
                ppmProc.destroyForcibly();
                return "";
            }

            tempPng = new File(prefixPath + "-1.png");
            if (!tempPng.exists() || tempPng.length() == 0) {
                return "";
            }

            // 2. Run Tesseract on PNG -> output to prefixPath_out.txt (prevents stdout pipe deadlock)
            String outPrefix = prefixPath + "_out";
            ProcessBuilder tessPb = new ProcessBuilder(
                    tesseractBinary, tempPng.getAbsolutePath(), outPrefix, "--psm", "6"
            );
            tessPb.environment().putAll(ocrEnv);
            tessPb.redirectErrorStream(true);
            tessPb.redirectOutput(ProcessBuilder.Redirect.DISCARD);

            Process tessProc = tessPb.start();
            boolean tessDone = tessProc.waitFor(20, TimeUnit.SECONDS);
            if (!tessDone) {
                tessProc.destroyForcibly();
                return "";
            }

            tempTxt = new File(outPrefix + ".txt");
            if (tempTxt.exists()) {
                return Files.readString(tempTxt.toPath());
            }
            return "";

        } catch (Exception e) {
            e.printStackTrace();
            return "";
        } finally {
            if (tempPng != null && tempPng.exists()) {
                tempPng.delete();
            }
            if (tempTxt != null && tempTxt.exists()) {
                tempTxt.delete();
            }
            if (tempPrefix != null && tempPrefix.exists()) {
                tempPrefix.delete();
            }
        }
    }

    /**
     * Organizes selected items by copying/moving them to the target directory.
     */
    public Map<String, Object> organizeToDirectory(List<ScanItemDto> items, String targetDirStr, boolean moveFiles) throws IOException {
        Path targetDir = Paths.get(targetDirStr);
        if (!Files.exists(targetDir)) {
            Files.createDirectories(targetDir);
        }

        int successCount = 0;
        int failedCount = 0;
        List<Map<String, String>> processedFiles = new ArrayList<>();

        for (ScanItemDto item : items) {
            if (!item.isSelected()) continue;

            Path sourcePath = null;
            if (item.getOriginalFilePath() != null && !item.getOriginalFilePath().isBlank()) {
                sourcePath = Paths.get(item.getOriginalFilePath());
            } else if (item.getTempStoragePath() != null) {
                sourcePath = Paths.get(item.getTempStoragePath());
            }

            if (sourcePath == null || !Files.exists(sourcePath)) {
                failedCount++;
                continue;
            }

            String targetFileName = sanitizeFileName(item.getProposedFileName());
            if (!targetFileName.toLowerCase().endsWith(".pdf")) {
                targetFileName += ".pdf";
            }

            Path destPath = resolveUniqueDestination(targetDir, targetFileName);

            try {
                if (moveFiles) {
                    Files.move(sourcePath, destPath, StandardCopyOption.REPLACE_EXISTING);
                } else {
                    Files.copy(sourcePath, destPath, StandardCopyOption.REPLACE_EXISTING);
                }
                successCount++;

                Map<String, String> fInfo = new HashMap<>();
                fInfo.put("original", item.getOriginalFileName());
                fInfo.put("renamed", destPath.getFileName().toString());
                fInfo.put("destPath", destPath.toAbsolutePath().toString());
                processedFiles.add(fInfo);
            } catch (Exception e) {
                e.printStackTrace();
                failedCount++;
            }
        }

        Map<String, Object> result = new HashMap<>();
        result.put("successCount", successCount);
        result.put("failedCount", failedCount);
        result.put("targetDirectory", targetDir.toAbsolutePath().toString());
        result.put("files", processedFiles);
        return result;
    }

    /**
     * Creates a ZIP file containing the selected renamed PDFs.
     */
    public byte[] createRenamedZip(List<ScanItemDto> items) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try (ZipOutputStream zos = new ZipOutputStream(baos)) {
            Set<String> usedNames = new HashSet<>();

            for (ScanItemDto item : items) {
                if (!item.isSelected()) continue;

                Path sourcePath = null;
                if (item.getOriginalFilePath() != null && !item.getOriginalFilePath().isBlank()) {
                    sourcePath = Paths.get(item.getOriginalFilePath());
                } else if (item.getTempStoragePath() != null) {
                    sourcePath = Paths.get(item.getTempStoragePath());
                }

                if (sourcePath == null || !Files.exists(sourcePath)) continue;

                String entryName = sanitizeFileName(item.getProposedFileName());
                if (!entryName.toLowerCase().endsWith(".pdf")) entryName += ".pdf";

                // Ensure unique zip entry name
                String base = entryName.substring(0, entryName.length() - 4);
                int counter = 1;
                while (usedNames.contains(entryName)) {
                    entryName = base + "_" + counter + ".pdf";
                    counter++;
                }
                usedNames.add(entryName);

                ZipEntry zipEntry = new ZipEntry(entryName);
                zos.putNextEntry(zipEntry);
                Files.copy(sourcePath, zos);
                zos.closeEntry();
            }
        }
        return baos.toByteArray();
    }

    private Path resolveUniqueDestination(Path dir, String fileName) {
        Path target = dir.resolve(fileName);
        if (!Files.exists(target)) {
            return target;
        }

        String baseName = fileName;
        String ext = "";
        int dot = fileName.lastIndexOf('.');
        if (dot > 0) {
            baseName = fileName.substring(0, dot);
            ext = fileName.substring(dot);
        }

        int counter = 1;
        while (Files.exists(target)) {
            target = dir.resolve(baseName + "_" + counter + ext);
            counter++;
        }
        return target;
    }

    private String sanitizeFileName(String name) {
        if (name == null || name.isBlank()) return "document.pdf";
        return name.replaceAll("[\\\\/:*?\"<>|]", "_").trim();
    }

    private Path getSessionDirectory(String sessionId) {
        String cleanId = sessionId.replaceAll("[^a-zA-Z0-9_-]", "");
        return Paths.get(System.getProperty("java.io.tmpdir"), "dhoomakedu_scans", cleanId);
    }

    /**
     * Cross-checks scanned items against all active employees in the DB.
     * Rule: AEOLOGIC employees expect both MPR and LAC; AKAL employees expect only MPR.
     */
    public List<Map<String, Object>> buildCompletenessChecklist(List<ScanItemDto> scannedItems) {
        List<workorder> allWorkorders = theWorkorderService.findAll();
        List<Map<String, Object>> checklist = new ArrayList<>();

        for (workorder wo : allWorkorders) {
            if (wo.getEmpId() == null) continue;

            employee emp = wo.getEmpId();
            Long empId = emp.getId();
            String empName = (emp.getFirst_name() + " " + emp.getLast_name()).trim();
            String agency = wo.getAgency() != null ? wo.getAgency().toUpperCase() : "UNKNOWN";
            boolean isAkal = "AKAL".equalsIgnoreCase(agency);
            boolean isExpired = wo.isExpired();

            boolean mprFound = false;
            boolean lacFound = false;

            for (ScanItemDto item : scannedItems) {
                boolean matchesEmp = (item.getEmpId() != null && item.getEmpId().equals(empId))
                        || (wo.getWoNumber() != null && wo.getWoNumber().equalsIgnoreCase(item.getWoNumber()));
                if (matchesEmp) {
                    if ("MPR".equalsIgnoreCase(item.getDocType())) mprFound = true;
                    if ("LAC".equalsIgnoreCase(item.getDocType())) lacFound = true;
                }
            }

            // Skip expired work orders unless one of their docs was actually scanned
            if (isExpired && !mprFound && !lacFound) {
                continue;
            }

            boolean complete = isAkal ? mprFound : (mprFound && lacFound);

            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("empId", empId);
            entry.put("employeeName", empName);
            entry.put("agency", agency);
            entry.put("woNumber", wo.getWoNumber());
            entry.put("isAkal", isAkal);
            entry.put("isExpired", isExpired);
            entry.put("mprFound", mprFound);
            entry.put("lacFound", isAkal ? null : lacFound);
            entry.put("complete", complete);
            checklist.add(entry);
        }

        // Sort incomplete items first so missing docs stand out, then by name
        checklist.sort((a, b) -> {
            boolean compA = Boolean.TRUE.equals(a.get("complete"));
            boolean compB = Boolean.TRUE.equals(b.get("complete"));
            if (compA != compB) return compA ? 1 : -1;
            return ((String) a.get("employeeName")).compareToIgnoreCase((String) b.get("employeeName"));
        });

        return checklist;
    }
}

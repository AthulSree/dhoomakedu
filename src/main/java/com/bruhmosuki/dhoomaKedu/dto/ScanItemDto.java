package com.bruhmosuki.dhoomaKedu.dto;

public class ScanItemDto {
    private String id;
    private String originalFileName;
    private String originalFilePath;
    private String docType; // "MPR", "LAC", "ATTENDANCE", "UNKNOWN"
    private String woNumber;
    private String projectNo;
    private String employeeName;
    private Long empId;
    private String agency;
    private String proposedFileName;
    private String status; // "MATCHED", "PARTIAL", "UNMATCHED"
    private boolean selected;
    private long fileSizeBytes;
    private String snippet;
    private String tempStoragePath;

    public ScanItemDto() {
        this.selected = true;
    }

    public ScanItemDto(String id, String originalFileName, String originalFilePath, String docType,
                       String woNumber, String projectNo, String employeeName, String proposedFileName,
                       String status, boolean selected, long fileSizeBytes, String snippet) {
        this.id = id;
        this.originalFileName = originalFileName;
        this.originalFilePath = originalFilePath;
        this.docType = docType;
        this.woNumber = woNumber;
        this.projectNo = projectNo;
        this.employeeName = employeeName;
        this.proposedFileName = proposedFileName;
        this.status = status;
        this.selected = selected;
        this.fileSizeBytes = fileSizeBytes;
        this.snippet = snippet;
    }

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getOriginalFileName() {
        return originalFileName;
    }

    public void setOriginalFileName(String originalFileName) {
        this.originalFileName = originalFileName;
    }

    public String getOriginalFilePath() {
        return originalFilePath;
    }

    public void setOriginalFilePath(String originalFilePath) {
        this.originalFilePath = originalFilePath;
    }

    public String getDocType() {
        return docType;
    }

    public void setDocType(String docType) {
        this.docType = docType;
    }

    public String getWoNumber() {
        return woNumber;
    }

    public void setWoNumber(String woNumber) {
        this.woNumber = woNumber;
    }

    public String getProjectNo() {
        return projectNo;
    }

    public void setProjectNo(String projectNo) {
        this.projectNo = projectNo;
    }

    public String getEmployeeName() {
        return employeeName;
    }

    public void setEmployeeName(String employeeName) {
        this.employeeName = employeeName;
    }

    public Long getEmpId() {
        return empId;
    }

    public void setEmpId(Long empId) {
        this.empId = empId;
    }

    public String getAgency() {
        return agency;
    }

    public void setAgency(String agency) {
        this.agency = agency;
    }

    public String getProposedFileName() {
        return proposedFileName;
    }

    public void setProposedFileName(String proposedFileName) {
        this.proposedFileName = proposedFileName;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public boolean isSelected() {
        return selected;
    }

    public void setSelected(boolean selected) {
        this.selected = selected;
    }

    public long getFileSizeBytes() {
        return fileSizeBytes;
    }

    public void setFileSizeBytes(long fileSizeBytes) {
        this.fileSizeBytes = fileSizeBytes;
    }

    public String getSnippet() {
        return snippet;
    }

    public void setSnippet(String snippet) {
        this.snippet = snippet;
    }

    public String getTempStoragePath() {
        return tempStoragePath;
    }

    public void setTempStoragePath(String tempStoragePath) {
        this.tempStoragePath = tempStoragePath;
    }
}

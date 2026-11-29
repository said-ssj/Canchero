package pe.canchero.backend.web.controller;

import java.time.LocalDate;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.*;
import pe.canchero.backend.service.GlobalDashboardService;
import pe.canchero.backend.web.dto.AuthUserDto;

@RestController
@RequestMapping("/api/admin/dashboard")
public class GlobalDashboardController {
    private final GlobalDashboardService service;
    public GlobalDashboardController(GlobalDashboardService service){this.service=service;}
    @GetMapping
    public GlobalDashboardService.Dashboard read(@RequestAttribute("auth.user") AuthUserDto user,
        @RequestParam(required=false) @DateTimeFormat(iso=DateTimeFormat.ISO.DATE) LocalDate desde,
        @RequestParam(required=false) @DateTimeFormat(iso=DateTimeFormat.ISO.DATE) LocalDate hasta,
        jakarta.servlet.http.HttpServletResponse response){
        response.setHeader("Cache-Control","no-store");
        return service.read(user,desde,hasta);
    }
}

package com.padle.core.web.clubs;

import com.padle.core.application.clubs.ClubAdminReadPort;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Controller;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;

@Controller
@RequestMapping("/clubs")
@Transactional(readOnly = true)
public class ClubViewController {
    private final ClubAdminReadPort clubs;
    private final ClubPageMapper mapper;

    public ClubViewController(ClubAdminReadPort clubs, ClubPageMapper mapper) {
        this.clubs = clubs;
        this.mapper = mapper;
    }

    @GetMapping
    public String listClubs(Model model) {
        model.addAttribute("isAuthenticated", isAuthenticated());
        model.addAttribute("clubs", clubs.findActive().stream().map(mapper::toPage).toList());
        return "clubs/list";
    }

    @GetMapping("/{id}")
    public String viewClub(@PathVariable Long id, Model model) {
        model.addAttribute("isAuthenticated", isAuthenticated());
        return clubs.findProfileById(id)
                .map(club -> {
                    model.addAttribute("club", mapper.toPage(club));
                    return "clubs/view";
                })
                .orElse("redirect:/clubs");
    }

    private boolean isAuthenticated() {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        return authentication != null && authentication.isAuthenticated()
                && !"anonymousUser".equals(authentication.getName());
    }
}

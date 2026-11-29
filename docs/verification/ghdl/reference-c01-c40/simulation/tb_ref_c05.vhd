-- Expected values from the reference circuit's own nets, not from P8B.
library ieee; use ieee.std_logic_1164.all;
entity tb_ref_c05 is end entity;
architecture sim of tb_ref_c05 is
  signal in_a : std_logic := '0';
  signal out_z : std_logic;
begin
  dut : entity work.ref_c05 port map (in_a => in_a, out_z => out_z);
  process begin
    in_a <= '0'; wait for 1 ns;
    assert out_z = '0' report "ref_c05: inputs 0 output out_z expected 0" severity failure;
    in_a <= '1'; wait for 1 ns;
    assert out_z = '0' report "ref_c05: inputs 1 output out_z expected 0" severity failure;
    report "PASS ref_c05: 2 combinations" severity note;
    wait;
  end process;
end architecture;
